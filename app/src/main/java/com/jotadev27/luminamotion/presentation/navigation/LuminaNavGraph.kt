package com.jotadev27.luminamotion.presentation.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.jotadev27.luminamotion.presentation.home.HomeRoute
import com.jotadev27.luminamotion.presentation.preview.WallpaperPreviewRoute
import com.jotadev27.luminamotion.presentation.splash.SplashRoute


/**
 * Single source of truth for navigation.
 *
 * Screens switch instantly (no animation) and system Back supports the
 * predictive gesture. Clicks are ignored
 * while a transition is running so a double tap can't open two previews or pop
 * Home and leave a blank screen.
 */
@Composable
fun LuminaNavGraph(
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    NavHost(
        navController = navController,
        startDestination = LuminaDestination.Splash.route,
        modifier = modifier,
        // Instant screen switches. A cross-fade draws both screens at once for
        // every frame of the animation, which is what dropped frames on low-end
        // phones and dipped through black when opening a video.
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None },
    ) {
        composable(LuminaDestination.Splash.route) {
            SplashRoute(
                onTimeout = {
                    navController.navigate(LuminaDestination.Home.route) {
                        // Drop the splash so Back from Home exits the app.
                        popUpTo(LuminaDestination.Splash.route) { inclusive = true }
                    }
                },
            )
        }

        composable(LuminaDestination.Home.route) { entry ->
            HomeRoute(
                onVideoClick = { video ->
                    if (entry.isResumed()) {
                        navController.navigate(
                            LuminaDestination.Preview.createRoute(video.uri, video.id, video.title),
                        ) { launchSingleTop = true }
                    }
                },
            )
        }

        composable(
            route = LuminaDestination.Preview.route,
            arguments = listOf(
                navArgument(LuminaDestination.Preview.ARG_VIDEO_URI) { type = NavType.StringType },
                navArgument(LuminaDestination.Preview.ARG_ID) {
                    type = NavType.LongType
                    defaultValue = 0L
                },
                navArgument(LuminaDestination.Preview.ARG_TITLE) {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { entry ->
            WallpaperPreviewRoute(
                onBack = { if (entry.isResumed()) navController.popBackStack() },
                // Applied from the system screen: back to the list.
                onApplied = {
                    navController.popBackStack(LuminaDestination.Home.route, inclusive = false)
                },
            )
        }
    }
}

private fun NavBackStackEntry.isResumed() =
    lifecycle.currentState == Lifecycle.State.RESUMED
