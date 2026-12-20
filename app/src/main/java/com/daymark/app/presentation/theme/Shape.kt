package com.daymark.app.presentation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val DaymarkShapes = Shapes(
    extraSmall = RoundedCornerShape(DaymarkRadii.Xs),
    small = RoundedCornerShape(DaymarkRadii.Md),
    medium = RoundedCornerShape(DaymarkRadii.Md),
    large = RoundedCornerShape(DaymarkRadii.Lg),
    extraLarge = RoundedCornerShape(DaymarkRadii.Xl),
)

object DaymarkSpacing {
    val GutterXs = 4.dp
    val GutterSm = 8.dp
    val GutterMd = 16.dp
    val GutterLg = 24.dp
    val GutterXl = 32.dp
    val Section = 24.dp
    val PageMargin = 16.dp
}
