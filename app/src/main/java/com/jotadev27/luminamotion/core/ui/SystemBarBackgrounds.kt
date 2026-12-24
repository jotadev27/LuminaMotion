package com.jotadev27.luminamotion.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsEndWidth
import androidx.compose.foundation.layout.windowInsetsStartWidth
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * A solid background for the system's back / home / recents buttons, wherever
 * they are, so content never shows behind them. Phones that use gestures have
 * no buttons to cover, and there this draws nothing.
 */
@Composable
fun BoxScope.NavigationButtonsBackground(color: Color) {
    val buttons = WindowInsets.tappableElement
    Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsBottomHeight(buttons).background(color))
    Spacer(Modifier.align(Alignment.CenterStart).fillMaxHeight().windowInsetsStartWidth(buttons).background(color))
    Spacer(Modifier.align(Alignment.CenterEnd).fillMaxHeight().windowInsetsEndWidth(buttons).background(color))
}

/** A solid background for the clock and notification icons. */
@Composable
fun BoxScope.StatusBarBackground(color: Color) {
    Spacer(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars)
            .background(color),
    )
}
