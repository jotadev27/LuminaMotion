package com.jotadev27.luminamotion.presentation.home.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jotadev27.luminamotion.core.media.VideoThumbnail
import com.jotadev27.luminamotion.core.media.rememberThumbnail
import com.jotadev27.luminamotion.core.theme.Dimens
import com.jotadev27.luminamotion.domain.model.DeviceVideo
import kotlinx.coroutines.flow.first

private val TileShape = RoundedCornerShape(Dimens.RadiusTile)
private val LabelColor = Color.Black.copy(alpha = 0.55f)

/**
 * A 9:16 tile: the system thumbnail and a small duration label.
 *
 * It is painted as one rounded rectangle filled with the picture, not as a
 * background, plus an image, cut by a rounded clip. It looks the same, but with
 * a dozen tiles moving at once it's far less work for a budget phone's GPU.
 */
@Composable
fun VideoGridItem(
    video: DeviceVideo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumbnail by rememberThumbnail(remember(video.uri) { VideoThumbnail(video.uri, video.id) })
    // Clipping every tile costs almost as much as drawing them, and only the
    // touch ripple needs it: clip a tile from the moment it is first pressed.
    val interactions = remember { MutableInteractionSource() }
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(interactions) {
        interactions.interactions.first { it is PressInteraction.Press }
        touched = true
    }
    val emptyColor = MaterialTheme.colorScheme.surfaceContainer
    Box(
        modifier = modifier
            .aspectRatio(9f / 16f)
            .drawWithCache {
                val fill = thumbnail?.let { croppedTo(it, size) } ?: SolidColor(emptyColor)
                val radius = CornerRadius(Dimens.RadiusTile.toPx())
                onDrawBehind { drawRoundRect(fill, cornerRadius = radius) }
            }
            .then(if (touched) Modifier.clip(TileShape) else Modifier)
            .clickable(interactions, LocalIndication.current, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = video.title },
    ) {
        Text(
            text = video.durationLabel,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .drawWithCache {
                    val radius = CornerRadius(6.dp.toPx())
                    onDrawBehind { drawRoundRect(LabelColor, cornerRadius = radius) }
                }
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** A brush that paints [bitmap] centred and cropped to fill [size]. */
private fun croppedTo(bitmap: Bitmap, size: Size): Brush {
    val scale = maxOf(size.width / bitmap.width, size.height / bitmap.height)
    val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    shader.setLocalMatrix(
        Matrix().apply {
            setScale(scale, scale)
            postTranslate((size.width - bitmap.width * scale) / 2f, (size.height - bitmap.height * scale) / 2f)
        },
    )
    return ShaderBrush(shader)
}
