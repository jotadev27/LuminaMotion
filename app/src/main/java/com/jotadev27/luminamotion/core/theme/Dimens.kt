package com.jotadev27.luminamotion.core.theme

import androidx.compose.ui.unit.dp

/** Spacing & shape tokens. One 4-dp grid, a few radii, nothing more. */
object Dimens {
    val Space1 = 4.dp
    val Space2 = 8.dp
    val Space3 = 12.dp
    val Space4 = 16.dp
    val Space5 = 20.dp
    val Space6 = 24.dp
    val Space8 = 32.dp

    val RadiusTile = 10.dp
    val RadiusCard = 16.dp
    val RadiusSheet = 24.dp

    /** Below this width the layout is "phone"; above, side panels and more columns. */
    val WideBreakpoint = 600.dp
    val SidePanelWidth = 380.dp
    val ContentMaxWidth = 560.dp
}
