package com.jotadev27.luminamotion.presentation.splash

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.content.ContextCompat
import coil.imageLoader
import coil.request.ImageRequest
import com.jotadev27.luminamotion.LuminaApp
import com.jotadev27.luminamotion.R
import com.jotadev27.luminamotion.core.media.VideoThumbnail
import com.jotadev27.luminamotion.core.theme.Dimens
import com.jotadev27.luminamotion.core.theme.PaperFaint
import com.jotadev27.luminamotion.core.ui.rememberAppVersion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the branded presentation lingers before handing off to Home. */
private const val SPLASH_DURATION_MS = 2200L

/** Thumbnails warmed up during the splash (about the first screen of the grid). */
private const val PREFETCH_THUMBNAILS = 18

/**
 * Branded presentation with the author credit. While it's on screen the video
 * list and the first thumbnails are loaded in the background, so Home appears
 * already filled instead of loading after the splash.
 */
@Composable
fun SplashRoute(
    onTimeout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
            launch {
                val app = context.applicationContext as LuminaApp
                val videos = runCatching { app.container.getDeviceVideos() }.getOrNull().orEmpty()
                val loader = context.imageLoader
                videos.take(PREFETCH_THUMBNAILS).forEach { video ->
                    loader.enqueue(
                        ImageRequest.Builder(context)
                            .data(VideoThumbnail(video.uri, video.id))
                            .build(),
                    )
                }
            }
        }
        delay(SPLASH_DURATION_MS)
        onTimeout()
    }
    SplashScreen(modifier = modifier)
}

@Composable
fun SplashScreen(modifier: Modifier = Modifier) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(durationMillis = 600)) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer { this.alpha = alpha.value },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(152.dp),
            )
            Text(
                text = "Lumina Motion",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(Dimens.Space1))
            Text(
                text = "Welcome to Lumina Motion",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text(
            text = "DESIGN BY jotadev27  ·  v${rememberAppVersion()}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.12.em,
            color = PaperFaint,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = Dimens.Space6)
                .graphicsLayer { this.alpha = alpha.value },
        )
    }
}
