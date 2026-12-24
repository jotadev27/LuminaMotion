package com.jotadev27.luminamotion.presentation.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jotadev27.luminamotion.core.media.VideoThumbnail
import com.jotadev27.luminamotion.core.media.preloadThumbnails
import com.jotadev27.luminamotion.core.theme.Dimens
import com.jotadev27.luminamotion.core.theme.PaperFaint
import com.jotadev27.luminamotion.core.ui.StatusBarBackground
import com.jotadev27.luminamotion.core.ui.rememberAppVersion
import com.jotadev27.luminamotion.core.ui.rememberHaptics
import com.jotadev27.luminamotion.domain.model.DeviceVideo
import com.jotadev27.luminamotion.presentation.LuminaViewModelFactory
import com.jotadev27.luminamotion.presentation.home.components.VideoGridItem
import kotlinx.coroutines.flow.first

/** Permission to read the user's videos (version-dependent). */
private val VIDEO_PERMISSION =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_VIDEO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

/** Stateful entry point: owns the media-permission flow and the ViewModel. */
@Composable
fun HomeRoute(
    onVideoClick: (DeviceVideo) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(factory = LuminaViewModelFactory.Home),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    fun granted() = ContextCompat.checkSelfPermission(context, VIDEO_PERMISSION) ==
        PackageManager.PERMISSION_GRANTED

    var hasPermission by remember { mutableStateOf(granted()) }
    var askedOnce by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { ok ->
        hasPermission = ok
        if (ok) viewModel.refresh()
    }

    LaunchedEffect(Unit) {
        if (!hasPermission && !askedOnce) {
            askedOnce = true
            permissionLauncher.launch(VIDEO_PERMISSION)
        }
    }

    // Runs on first show and every time the user comes back — silently, no spinner.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasPermission = granted()
        if (hasPermission) viewModel.refresh()
    }

    HomeScreen(
        uiState = uiState,
        hasPermission = hasPermission,
        onGrantPermission = { permissionLauncher.launch(VIDEO_PERMISSION) },
        onVideoClick = onVideoClick,
        modifier = modifier,
    )
}

/** Stateless content — driven entirely by [HomeUiState] + permission flag. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    uiState: HomeUiState,
    hasPermission: Boolean,
    onGrantPermission: () -> Unit,
    onVideoClick: (DeviceVideo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bars = WindowInsets.systemBars.asPaddingValues()
    val version = rememberAppVersion()
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val wide = maxWidth >= Dimens.WideBreakpoint
        val side = if (wide) Dimens.Space8 else Dimens.Space4
        // Phones: 3 columns. Tablets / landscape: as many ~150 dp columns as fit.
        val columns = if (wide) GridCells.Adaptive(150.dp) else GridCells.Fixed(3)

        // Rows about to appear are prepared (thumbnail included) during the
        // pauses between frames, and those just gone are kept for a while.
        val gridState = rememberLazyGridState(
            cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 0.6f, behindFraction = 0.4f) },
        )
        // The rest of the thumbnails are loaded while the user isn't scrolling,
        // so that a fast fling finds them ready.
        val context = LocalContext.current
        LaunchedEffect(uiState.videos) {
            preloadThumbnails(
                context = context,
                thumbnails = uiState.videos.map { VideoThumbnail(it.uri, it.id) },
                waitUntilIdle = { snapshotFlow { gridState.isScrollInProgress }.first { !it } },
            )
        }
        LazyVerticalGrid(
            state = gridState,
            columns = columns,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = side,
                end = side,
                top = bars.calculateTopPadding() + Dimens.Space6,
                bottom = bars.calculateBottomPadding() + Dimens.Space6,
            ),
            horizontalArrangement = Arrangement.spacedBy(Dimens.Space1 + 2.dp),
            verticalArrangement = Arrangement.spacedBy(Dimens.Space1 + 2.dp),
        ) {
            fullWidth("title") {
                Text(
                    text = "Wallpapers",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(bottom = Dimens.Space4),
                )
            }

            when {
                !hasPermission -> fullWidth("permission") {
                    Message(
                        title = "Allow access to your videos",
                        body = "Lumina needs them to show them here. They're only read; nothing leaves your phone.",
                        action = "Allow access",
                        onAction = onGrantPermission,
                    )
                }

                uiState.isLoading -> fullWidth("loading") {
                    Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                uiState.videos.isEmpty() -> fullWidth("empty") {
                    Message(
                        title = "No videos yet",
                        body = "Record or download a video and it will show up here.",
                    )
                }

                else -> {
                    fullWidth("section") {
                        Row(
                            modifier = Modifier.padding(bottom = Dimens.Space3),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Text(
                                text = "Your videos",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Spacer(Modifier.width(Dimens.Space2))
                            Text(
                                text = uiState.videos.size.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                    }
                    items(
                        items = uiState.videos,
                        key = { it.id },
                        contentType = { "video" },
                    ) { video ->
                        VideoGridItem(video = video, onClick = { onVideoClick(video) })
                    }
                }
            }

            fullWidth("footer") {
                Text(
                    text = "Lumina Motion v$version · jotadev27",
                    style = MaterialTheme.typography.labelSmall,
                    color = PaperFaint,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Dimens.Space8),
                )
            }
        }

        StatusBarBackground(MaterialTheme.colorScheme.background)
    }
}

private fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key) { content() }
}

@Composable
private fun Message(
    title: String,
    body: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Dimens.Space8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.Space2),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
        if (action != null && onAction != null) {
            Spacer(Modifier.height(Dimens.Space2))
            val haptics = rememberHaptics()
            Button(
                onClick = {
                    haptics.tap()
                    onAction()
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) { Text(action) }
        }
    }
}
