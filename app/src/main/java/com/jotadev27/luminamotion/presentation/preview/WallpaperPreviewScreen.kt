package com.jotadev27.luminamotion.presentation.preview

import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.jotadev27.luminamotion.core.media.BackgroundVideoPlayer
import com.jotadev27.luminamotion.core.theme.Dimens
import com.jotadev27.luminamotion.core.ui.BackArrow
import com.jotadev27.luminamotion.core.ui.VideoPlayer
import com.jotadev27.luminamotion.core.wallpaper.LiveWallpaperLauncher
import com.jotadev27.luminamotion.presentation.LuminaViewModelFactory

/** Stateful entry point wired to [PreviewViewModel] via the DI factory. */
@Composable
fun WallpaperPreviewRoute(
    onBack: () -> Unit,
    onApplied: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PreviewViewModel = viewModel(factory = LuminaViewModelFactory.Preview),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    // Back from the system wallpaper screen: if it was applied, go straight
    // back to the list instead of showing this preview again.
    val chooser = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val applied = result.resultCode == Activity.RESULT_OK ||
            LiveWallpaperLauncher.isActive(context)
        viewModel.onChooserClosed(applied)
        if (applied) onApplied()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                PreviewEvent.LaunchWallpaperChooser -> LiveWallpaperLauncher.open(context, chooser)
                is PreviewEvent.ShowMessage -> snackbar.showSnackbar(event.text)
            }
        }
    }

    WallpaperPreviewScreen(
        uiState = uiState,
        player = viewModel.player,
        snackbar = snackbar,
        actions = PreviewActions(
            onBack = onBack,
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
    player: BackgroundVideoPlayer,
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
                VideoStage(uiState, player, actions, Modifier.weight(1f).fillMaxHeight())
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
            VideoStage(uiState, player, actions, Modifier.fillMaxSize())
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

/** The video itself (it just plays — taps don't pause it) and the back button. */
@Composable
private fun VideoStage(
    uiState: PreviewUiState,
    player: BackgroundVideoPlayer,
    actions: PreviewActions,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        VideoPlayer(
            player = player,
            videoUri = uiState.videoUri,
            playWhenReady = true,
            muted = !uiState.isAudioOn,
            scaleToFit = uiState.scaleToFit,
            active = !uiState.isDone,
            onError = actions.onPlaybackError,
            modifier = Modifier.fillMaxSize(),
        )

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
                Icon(BackArrow, contentDescription = "Back")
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
