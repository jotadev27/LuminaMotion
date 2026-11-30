package com.jotadev27.luminamotion.presentation.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.jotadev27.luminamotion.core.media.VideoThumbnail
import com.jotadev27.luminamotion.core.theme.Dimens
import com.jotadev27.luminamotion.domain.model.DeviceVideo

private val TileShape = RoundedCornerShape(Dimens.RadiusTile)

/** A 9:16 tile: the system thumbnail and a small duration label. */
@Composable
fun VideoGridItem(
    video: DeviceVideo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val model = remember(video.uri) { VideoThumbnail(video.uri, video.id) }
    Box(
        modifier = modifier
            .aspectRatio(9f / 16f)
            .clip(TileShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = model,
            contentDescription = video.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Text(
            text = video.durationLabel,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
