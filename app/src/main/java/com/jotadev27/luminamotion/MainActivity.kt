package com.jotadev27.luminamotion

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.jotadev27.luminamotion.core.theme.LuminaMotionTheme
import com.jotadev27.luminamotion.core.ui.NavigationButtonsBackground
import com.jotadev27.luminamotion.presentation.navigation.LuminaNavGraph

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Bridges the cold-start window with the system splash so the app never
        // shows a black/blank screen while it loads. Must run before super().
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // The UI is always dark, so always use light system-bar icons.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            LuminaMotionTheme {
                // Transparent: the window already has this background color, and
                // painting the whole screen twice costs budget GPUs time.
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ) {
                    Box {
                        LuminaNavGraph()
                        NavigationButtonsBackground(MaterialTheme.colorScheme.background)
                    }
                }
            }
        }
    }
}
