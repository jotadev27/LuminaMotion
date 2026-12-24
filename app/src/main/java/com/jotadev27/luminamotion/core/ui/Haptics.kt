package com.jotadev27.luminamotion.core.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * Short vibrations for buttons. They go through the system's touch feedback:
 * no permission needed, tuned by each phone, and silent if the user turned
 * "touch vibration" off. Older versions of Android get the closest effect.
 */
class Haptics(private val view: View) {

    /** Plain buttons, like going back. */
    fun tap() = perform(HapticFeedbackConstants.VIRTUAL_KEY)

    fun toggle(on: Boolean) = perform(
        when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> HapticFeedbackConstants.VIRTUAL_KEY
            on -> HapticFeedbackConstants.TOGGLE_ON
            else -> HapticFeedbackConstants.TOGGLE_OFF
        },
    )

    /** The main action of a screen: a bit stronger. */
    fun confirm() = perform(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        },
    )

    private fun perform(effect: Int) {
        view.performHapticFeedback(effect)
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}
