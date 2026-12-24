package com.jotadev27.luminamotion.core.media

import com.jotadev27.luminamotion.domain.model.ContentBounds
import kotlin.math.abs

/**
 * Finds black bars that are part of the video file itself (a horizontal clip
 * exported inside a vertical video, or the other way round).
 *
 * Being strict matters more than catching every case: a wallpaper with a black
 * background and something in the middle ("AMOLED" style) must not be mistaken
 * for a clip with bars. Real bars come in pairs of the same size and end in a
 * straight edge, with picture across most of its length.
 */
object BlackBars {

    sealed interface Result {
        /** The frame is (almost) all dark: look at a later one. */
        data object Unknown : Result
        data object None : Result
        data class Found(val bounds: ContentBounds) : Result
    }

    /** [pixels] is a small ARGB copy of a frame, [width] × [height]. */
    fun detect(pixels: IntArray, width: Int, height: Int): Result {
        val dark = BooleanArray(width * height) { luma(pixels[it]) <= DARK }
        if (dark.count { !it } < width * height / 50) return Result.Unknown

        fun rowLit(y: Int) = (0 until width).count { !dark[y * width + it] } / width.toFloat()
        fun columnLit(x: Int) = (0 until height).count { !dark[it * width + x] } / height.toFloat()

        val rows = pair(height, ::rowLit)
        val columns = pair(width, ::columnLit)
        // Bars on all four sides at once would be a small picture floating in
        // black; that is much more likely to be on purpose.
        val bounds = when {
            rows != null && columns == null ->
                ContentBounds(0f, rows.first / height.toFloat(), 1f, rows.second / height.toFloat())
            columns != null && rows == null ->
                ContentBounds(columns.first / width.toFloat(), 0f, columns.second / width.toFloat(), 1f)
            else -> null
        }
        return if (bounds != null) Result.Found(bounds) else Result.None
    }

    /** Whether everything outside [bounds] is dark in this frame too. */
    fun isDarkOutside(bounds: ContentBounds, pixels: IntArray, width: Int, height: Int): Boolean {
        var outside = 0
        var lit = 0
        for (y in 0 until height) for (x in 0 until width) {
            val inside = (x + 1f) / width > bounds.left && x.toFloat() / width < bounds.right &&
                (y + 1f) / height > bounds.top && y.toFloat() / height < bounds.bottom
            if (!inside) {
                outside++
                if (luma(pixels[y * width + x]) > DARK) lit++
            }
        }
        return outside > 0 && lit <= outside / 50
    }

    /** First/last picture line (end exclusive) if there's a matching pair of bars. */
    private fun pair(size: Int, lit: (Int) -> Float): Pair<Int, Int>? {
        val first = (0 until size).firstOrNull { lit(it) > LIT_IN_BAR } ?: return null
        val last = (size - 1 downTo 0).first { lit(it) > LIT_IN_BAR }
        val before = first
        val after = size - 1 - last
        val minBar = size * MIN_BAR
        if (before < minBar || after < minBar) return null
        if (abs(before - after) > size * MAX_DIFFERENCE) return null
        // One line further in on each side: the edge itself is usually blended.
        val start = first + 1
        val end = last // exclusive, so this already drops the last line
        if (end - start < size * MIN_PICTURE) return null
        // A straight edge: just inside, most of the line has picture.
        val edge = 2
        val straight = (0 until edge).all { lit(start + it) >= EDGE_LIT && lit(end - 1 - it) >= EDGE_LIT }
        return if (straight) start to end else null
    }

    private fun luma(argb: Int): Int =
        ((argb shr 16 and 0xFF) * 54 + (argb shr 8 and 0xFF) * 183 + (argb and 0xFF) * 19) shr 8

    private const val DARK = 20
    private const val LIT_IN_BAR = 0.02f
    private const val EDGE_LIT = 0.4f
    private const val MIN_BAR = 0.03f
    private const val MAX_DIFFERENCE = 0.04f
    private const val MIN_PICTURE = 0.15f
}
