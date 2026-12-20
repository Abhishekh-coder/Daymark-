package com.daymark.app.presentation.theme

import androidx.compose.ui.unit.dp

/**
 * Centralized Daymark design tokens for spacing, radii, dimensions, borders, and elevation.
 * Screens and shared components should reference these tokens instead of scattering magic values.
 */
object DaymarkRadii {
    val Xs = 6.dp
    val Sm = 10.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 20.dp
    val Modal = 28.dp
}

object DaymarkSizes {
    val TouchTargetMin = 48.dp
    val ButtonHeight = 48.dp
    val HeaderLogoBox = 36.dp
    val IconXs = 12.dp
    val IconSm = 16.dp
    val IconMd = 20.dp
    val IconLg = 24.dp
    val AvatarSm = 40.dp
    val AvatarMd = 48.dp
    val AvatarLg = 80.dp
    val PriorityStripeWidth = 3.dp
    val ProgressBarHeight = 4.dp
    val DividerAlpha = 0.55f
}

object DaymarkBorders {
    val Hairline = 1.dp
    val Emphasized = 1.5.dp
}

object DaymarkElevation {
    val None = 0.dp
    val Card = 0.dp
    val Modal = 6.dp
}
