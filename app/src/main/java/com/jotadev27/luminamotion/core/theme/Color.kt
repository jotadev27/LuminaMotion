package com.jotadev27.luminamotion.core.theme

import androidx.compose.ui.graphics.Color

/**
 * Lumina color tokens — a quiet, neutral dark palette.
 *
 * The user's videos are the color in this app, so the chrome stays out of the
 * way: warm near-black surfaces, off-white text, and a single high-contrast
 * "ink" color for primary actions. No neon, no gradients.
 */

// Surfaces (warm near-black, stepping up in elevation)
val Ink900 = Color(0xFF0E0E0F)       // background
val Ink850 = Color(0xFF151516)
val Ink800 = Color(0xFF1B1B1D)
val Ink750 = Color(0xFF222224)
val Ink700 = Color(0xFF2A2A2D)
val Ink600 = Color(0xFF38383C)

// Text
val Paper = Color(0xFFEDEBE7)        // primary text & primary button
val PaperMuted = Color(0xFF9E9B96)   // secondary text
val PaperFaint = Color(0xFF6B6965)   // tertiary text / hints

// Semantic
val Danger = Color(0xFFF2B8B5)
