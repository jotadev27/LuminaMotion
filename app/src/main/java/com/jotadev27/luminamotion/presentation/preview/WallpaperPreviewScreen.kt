package com.jotadev27.luminamotion.presentation.preview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.Image
import com.jotadev27.luminamotion.core.media.VideoThumbnail
import com.jotadev27.luminamotion.core.media.rememberThumbnailPainter
import com.jotadev27.luminamotion.core.theme.Dimens
import com.jotadev27.luminamotion.core.ui.VideoPlayer
import com.jotadev27.luminamotion.core.wallpaper.LiveWallpaperLauncher
import com.jotadev27.luminamotion.presentation.LuminaViewModelFactory
import kotlinx.coroutines.flow.first

/** Stateful entry point wired to [PreviewViewModel] via the DI factory. */
@Composable
fun WallpaperPreviewRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PreviewViewModel = viewModel(factory = LuminaViewModelFactory.Preview),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                PreviewEvent.LaunchWallpaperChooser -> LiveWallpaperLauncher.launch(context)
                is PreviewEvent.ShowMessage -> snackbar.showSnackbar(event.text)
            }
        }
    }

    WallpaperPreviewScreen(
        uiState = uiState,
        snackbar = snackbar,
        actions = PreviewActions(
            onBack = onBack,
            onPlayToggled = viewModel::onPlayToggled,
            onAudioToggled = viewModel::onAudioToggled,
            onScaleToFitToggled = viewModel::onScaleToFitToggled,
            onDoubleTapOptionToggled = viewModel::onDoubleTapOptionToggled,
            onPlaybackError = viewModel::onPlaybackError,
            onSetWallpaper = viewModel::onSetWallpaper,
        ),
        modifier = modifier,
    )
}

/** Grouped callbacks so the stateless screen keeps a short signature. */
class PreviewActions(
    val onBack: () -> Unit,
    val onPlayToggled: () -> Unit,
    val onAudioToggled: () -> Unit,
    val onScaleToFitToggled: () -> Unit,
    val onDoubleTapOptionToggled: () -> Unit,
    val onPlaybackError: () -> Unit,
    val onSetWallpaper: () -> Unit,
)

/**
 * Phones (portrait): video full-bleed with the options in a bottom card.
 * Tablets and landscape: video on the left, options in a side panel.
 */
@Composable
fun WallpaperPreviewScreen(
    uiState: PreviewUiState,
    snackbar: SnackbarHostState,
    actions: PreviewActions,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        val sidePanel = maxWidth >= Dimens.WideBreakpoint && maxWidth > maxHeight
        if (sidePanel) {
            Row(Modifier.fillMaxSize()) {
                VideoStage(uiState, actions, Modifier.weight(1f).fillMaxHeight())
                Column(
                    modifier = Modifier
                        .width(Dimens.SidePanelWidth)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .systemBarsPadding()
                        .padding(Dimens.Space6),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Options(uiState, actions)
                }
            }
        } else {
            VideoStage(uiState, actions, Modifier.fillMaxSize())
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(Dimens.Space3)
                    .widthIn(max = Dimens.ContentMaxWidth)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Dimens.RadiusSheet))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(Dimens.Space5),
            ) {
                Options(uiState, actions)
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp),
        ) { data ->
            Snackbar(
                snackbarData = data,
                shape = RoundedCornerShape(Dimens.RadiusCard),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

/** The video itself, the back button and the tap-to-pause surface. */
@Composable
private fun VideoStage(
    uiState: PreviewUiState,
    actions: PreviewActions,
    modifier: Modifier = Modifier,
) {
    // Create the player only once the enter transition has finished (the entry
    // reaches RESUMED). Building ExoPlayer + its decoder mid-animation is what
    // made opening a video stutter on low-end phones; the cached thumbnail
    // covers the gap.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(lifecycle) {
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        ready = true
    }

    Box(modifier) {
        var firstFrame by remember(uiState.videoUri) { mutableStateOf(false) }
        if (ready && uiState.videoUri.isNotEmpty()) {
            VideoPlayer(
                videoUri = uiState.videoUri,
                playWhenReady = uiState.isPlaying,
                muted = !uiState.isAudioOn,
                scaleToFit = uiState.scaleToFit,
                onFirstFrame = { firstFrame = true },
                onError = actions.onPlaybackError,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // One thumbnail, drawn from the memory cache on the very first frame and
        // kept on top until the video has a frame to show — never a black gap.
        if (!firstFrame) {
            val thumbnail = remember(uiState.videoUri) {
                VideoThumbnail(uiState.videoUri, uiState.videoId)
            }
            Image(
                painter = rememberThumbnailPainter(thumbnail),
                contentDescription = null,
                contentScale = if (uiState.scaleToFit) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures(onTap = { actions.onPlayToggled() }) },
        )

        AnimatedVisibility(
            visible = !uiState.isPlaying && !uiState.isApplying,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = Color.White)
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .height(140.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.55f),
                        1f to Color.Transparent,
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .statusBarsPadding()
                .padding(Dimens.Space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = actions.onBack,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = Color.Black.copy(alpha = 0.35f),
                    contentColor = Color.White,
                ),
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Spacer(Modifier.width(Dimens.Space2))
            Text(
                text = uiState.title,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ColumnScope.Options(uiState: PreviewUiState, actions: PreviewActions) {
    val enabled = !uiState.isApplying
    OptionRow("Enable audio", uiState.isAudioOn, enabled, actions.onAudioToggled)
    OptionRow("Scale to fit", uiState.scaleToFit, enabled, actions.onScaleToFitToggled)
    OptionRow("Double-tap to pause/resume", uiState.doubleTapToToggle, enabled, actions.onDoubleTapOptionToggled)
    Spacer(Modifier.height(Dimens.Space4))
    Button(
        onClick = actions.onSetWallpaper,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.primary,
            disabledContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        if (uiState.isApplying) {
            // Copying the video usually takes a fraction of a second.
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        } else {
            Text("Set as wallpaper", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun OptionRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Space3),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}
