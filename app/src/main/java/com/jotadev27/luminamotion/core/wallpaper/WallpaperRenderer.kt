package com.jotadev27.luminamotion.core.wallpaper

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.jotadev27.luminamotion.domain.model.ContentBounds
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The only thing that ever draws on the wallpaper surface.
 *
 * It owns one EGL context bound to the wallpaper window for as long as the
 * surface lives. The video decoder renders into a [SurfaceTexture] (see
 * [videoSurface]) and each decoded frame is drawn here as a texture; the poster
 * is a second texture. Because the window surface never changes hands:
 *
 * - there is no gap with an empty surface between poster and video (the cause
 *   of black/white flashes when the decoder and the poster took turns),
 * - crop / stretch framing is computed here for both, identically, instead of
 *   relying on MediaCodec scaling modes that some OEMs don't honour,
 * - "scale to fit" needs no extra video-effects pipeline (which could render
 *   nothing and leave the wallpaper black).
 *
 * The video replaces the poster only once its first frame has arrived, so the
 * hand-off is seamless. All GL work runs on a dedicated thread.
 */
internal class WallpaperRenderer(windowSurface: Surface) {

    private val thread = HandlerThread("LuminaWallpaperGL").apply { start() }
    private val handler = Handler(thread.looper)

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var posterProgram = 0
    private var videoProgram = 0
    /** Attribute/uniform locations per program, looked up once: [aPos, aTex, uTexMatrix, uTex]. */
    private val posterLocations = IntArray(4)
    private val videoLocations = IntArray(4)
    /** One reusable vertex buffer: drawing allocates nothing per frame (no GC churn). */
    private val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val vertices = FloatArray(16)
    private var posterTexture = 0
    private var videoTexture = 0
    private var surfaceTexture: SurfaceTexture? = null

    /** Give this to the decoder (ExoPlayer.setVideoSurface). Null if GL failed. */
    @Volatile
    var videoSurface: Surface? = null
        private set

    // --- State (GL thread only) ---------------------------------------------
    private var width = 0
    private var height = 0
    private var fit = false
    private var bounds = FULL_FRAME
    private var posterWidth = 0
    private var posterHeight = 0
    private var videoWidth = 0
    private var videoHeight = 0
    private var showVideo = false
    private var videoFrameReady = false
    private val texMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    init {
        runAndWait { setUp(windowSurface) }
    }

    // --- Public API (any thread) --------------------------------------------

    fun setSize(width: Int, height: Int) = handler.post {
        this.width = width
        this.height = height
        draw()
    }

    /**
     * [fit]: stretch the whole picture to the screen, leaving out black bars
     * that are part of the file ([bounds]). Otherwise crop to fill.
     */
    fun setFraming(fit: Boolean, bounds: ContentBounds?) = handler.post {
        this.fit = fit
        this.bounds = bounds ?: FULL_FRAME
        draw()
    }

    /** The bitmap is uploaded and may be recycled by the caller afterwards. */
    fun setPoster(bitmap: Bitmap?) = runAndWait {
        if (bitmap == null || bitmap.isRecycled || posterTexture == 0) {
            posterWidth = 0
            posterHeight = 0
        } else {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, posterTexture)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            posterWidth = bitmap.width
            posterHeight = bitmap.height
        }
        draw()
    }

    /** Display size of the decoded video (rotation already applied). */
    fun setVideoSize(width: Int, height: Int) = handler.post {
        videoWidth = width
        videoHeight = height
        draw()
    }

    /** Start showing video frames (as soon as the first one arrives). */
    fun showVideo() = handler.post {
        showVideo = true
    }

    /**
     * Go back to the poster (new video selected or playback failed). When the
     * decoder is only released because the wallpaper was hidden, don't call
     * this: the last video frame stays in its texture and on screen, and the
     * next player continues from there.
     */
    fun showPoster() = handler.post {
        showVideo = false
        videoFrameReady = false
        draw()
    }

    /** Draws the current content again (e.g. onSurfaceRedrawNeeded). */
    fun redraw() = runAndWait { draw() }

    /** Must be called before the window surface is destroyed. Blocks briefly. */
    fun release() {
        runAndWait { tearDown() }
        thread.quitSafely()
    }

    // --- GL thread ----------------------------------------------------------

    private fun setUp(windowSurface: Surface) {
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1))
            val config = chooseConfig() ?: error("No EGL config")
            context = EGL14.eglCreateContext(
                display, config, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
            )
            check(context != EGL14.EGL_NO_CONTEXT)
            eglSurface = EGL14.eglCreateWindowSurface(
                display, config, windowSurface, intArrayOf(EGL14.EGL_NONE), 0,
            )
            check(eglSurface != EGL14.EGL_NO_SURFACE)
            check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context))

            posterProgram = buildProgram(POSTER_FRAGMENT)
            videoProgram = buildProgram(VIDEO_FRAGMENT)
            lookUpLocations(posterProgram, posterLocations)
            lookUpLocations(videoProgram, videoLocations)
            val textures = IntArray(2)
            GLES20.glGenTextures(2, textures, 0)
            posterTexture = textures[0]
            videoTexture = textures[1]
            configureTexture(GLES20.GL_TEXTURE_2D, posterTexture)
            configureTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture)

            val st = SurfaceTexture(videoTexture)
            st.setOnFrameAvailableListener({ onFrameAvailable() }, handler)
            surfaceTexture = st
            videoSurface = Surface(st)
        } catch (_: RuntimeException) {
            tearDown()
        }
    }

    private fun onFrameAvailable() {
        val st = surfaceTexture ?: return
        if (eglSurface == EGL14.EGL_NO_SURFACE) return
        runCatching {
            st.updateTexImage()
            st.getTransformMatrix(texMatrix)
        }
        if (showVideo) {
            videoFrameReady = true
            draw()
        }
    }

    private fun draw() {
        if (eglSurface == EGL14.EGL_NO_SURFACE || width <= 0 || height <= 0) return
        try {
            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            if (showVideo && videoFrameReady && videoWidth > 0 && videoHeight > 0) {
                drawQuad(videoProgram, videoLocations, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture, videoWidth, videoHeight, texMatrix, flipped = true)
            } else if (posterWidth > 0 && posterHeight > 0) {
                drawQuad(posterProgram, posterLocations, GLES20.GL_TEXTURE_2D, posterTexture, posterWidth, posterHeight, IDENTITY, flipped = false)
            }
            EGL14.eglSwapBuffers(display, eglSurface)
        } catch (_: RuntimeException) {
            // A lost surface is handled by the engine recreating the renderer.
        }
    }

    private fun drawQuad(
        program: Int,
        locations: IntArray,
        target: Int,
        texture: Int,
        contentWidth: Int,
        contentHeight: Int,
        matrix: FloatArray,
        /** SurfaceTexture coords grow upwards; bitmaps have row 0 at the top. */
        flipped: Boolean,
    ) {
        // Same rule for poster and video. "Scale to fit": the whole picture
        // stretched to the screen. Otherwise: crop to fill, keeping proportions.
        val ratio = (contentWidth.toFloat() / contentHeight) / (width.toFloat() / height)
        val sx: Float
        val sy: Float
        if (fit) {
            sx = 1f; sy = 1f
        } else if (ratio > 1f) {
            sx = ratio; sy = 1f
        } else {
            sx = 1f; sy = 1f / ratio
        }
        val part = if (fit) bounds else FULL_FRAME
        val top = if (flipped) 1f - part.top else part.top
        val bottom = if (flipped) 1f - part.bottom else part.bottom
        // BL, BR, TL, TR → (x, y, u, v)
        vertices[0] = -sx; vertices[1] = -sy; vertices[2] = part.left; vertices[3] = bottom
        vertices[4] = sx; vertices[5] = -sy; vertices[6] = part.right; vertices[7] = bottom
        vertices[8] = -sx; vertices[9] = sy; vertices[10] = part.left; vertices[11] = top
        vertices[12] = sx; vertices[13] = sy; vertices[14] = part.right; vertices[15] = top
        vertexBuffer.position(0)
        vertexBuffer.put(vertices)

        val aPos = locations[0]
        val aTex = locations[1]
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(target, texture)
        vertexBuffer.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
        GLES20.glEnableVertexAttribArray(aPos)
        vertexBuffer.position(2)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glUniformMatrix4fv(locations[2], 1, false, matrix, 0)
        GLES20.glUniform1i(locations[3], 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun tearDown() {
        videoSurface?.release()
        videoSurface = null
        surfaceTexture?.release()
        surfaceTexture = null
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
        }
        eglSurface = EGL14.EGL_NO_SURFACE
        context = EGL14.EGL_NO_CONTEXT
        display = EGL14.EGL_NO_DISPLAY
        posterTexture = 0
        videoTexture = 0
    }

    private fun chooseConfig(): EGLConfig? {
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val ok = EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0)
        return if (ok && count[0] > 0) configs[0] else null
    }

    private fun configureTexture(target: Int, texture: Int) {
        GLES20.glBindTexture(target, texture)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun lookUpLocations(program: Int, out: IntArray) {
        out[0] = GLES20.glGetAttribLocation(program, "aPos")
        out[1] = GLES20.glGetAttribLocation(program, "aTex")
        out[2] = GLES20.glGetUniformLocation(program, "uTexMatrix")
        out[3] = GLES20.glGetUniformLocation(program, "uTex")
    }

    private fun buildProgram(fragment: String): Int {
        val vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragment)
        return GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vs)
            GLES20.glAttachShader(it, fs)
            GLES20.glLinkProgram(it)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
        }
    }

    private fun compile(type: Int, source: String): Int =
        GLES20.glCreateShader(type).also {
            GLES20.glShaderSource(it, source)
            GLES20.glCompileShader(it)
        }

    private fun runAndWait(block: () -> Unit) {
        if (Thread.currentThread() == thread) {
            block()
            return
        }
        val latch = CountDownLatch(1)
        if (!handler.post { try { block() } finally { latch.countDown() } }) return
        latch.await(2, TimeUnit.SECONDS)
    }

    private companion object {
        val IDENTITY = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

        val FULL_FRAME = ContentBounds(0f, 0f, 1f, 1f)

        const val VERTEX =
            "attribute vec4 aPos; attribute vec4 aTex; uniform mat4 uTexMatrix; varying vec2 vTex;" +
                "void main(){ gl_Position = aPos; vTex = (uTexMatrix * aTex).xy; }"
        const val POSTER_FRAGMENT =
            "precision mediump float; varying vec2 vTex; uniform sampler2D uTex;" +
                "void main(){ gl_FragColor = texture2D(uTex, vTex); }"
        const val VIDEO_FRAGMENT =
            "#extension GL_OES_EGL_image_external : require\n" +
                "precision mediump float; varying vec2 vTex; uniform samplerExternalOES uTex;" +
                "void main(){ gl_FragColor = texture2D(uTex, vTex); }"
    }
}
