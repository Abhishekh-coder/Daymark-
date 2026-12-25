package com.daymark.app.presentation.theme

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Centralized Daymark design tokens for spacing, radii, dimensions, borders, and elevation.
 * Screens and shared components should reference these tokens instead of scattering magic values.
 */
enum class DaymarkWindowWidthClass {
    COMPACT,
    STANDARD,
    EXPANDED,
}

@Immutable
data class DaymarkLayoutSpec(
    val widthClass: DaymarkWindowWidthClass,
    val horizontalGutter: Dp,
    val maxContentWidth: Dp,
    val maxBottomBarWidth: Dp,
    val isCompact: Boolean,
)

object DaymarkLayoutTokens {
    val CompactBreakpoint = 360.dp
    val ExpandedBreakpoint = 600.dp
    val MaxContentWidth = 620.dp
    val MaxBottomBarWidth = 460.dp
    val CompactHorizontalGutter = 12.dp
    val StandardHorizontalGutter = 16.dp
    val ExpandedHorizontalGutter = 24.dp

    fun specForWidth(availableWidth: Dp): DaymarkLayoutSpec {
        val widthClass = when {
            availableWidth < CompactBreakpoint -> DaymarkWindowWidthClass.COMPACT
            availableWidth < ExpandedBreakpoint -> DaymarkWindowWidthClass.STANDARD
            else -> DaymarkWindowWidthClass.EXPANDED
        }
        val gutter = when (widthClass) {
            DaymarkWindowWidthClass.COMPACT -> CompactHorizontalGutter
            DaymarkWindowWidthClass.STANDARD -> StandardHorizontalGutter
            DaymarkWindowWidthClass.EXPANDED -> ExpandedHorizontalGutter
        }
        return DaymarkLayoutSpec(
            widthClass = widthClass,
            horizontalGutter = gutter,
            maxContentWidth = MaxContentWidth,
            maxBottomBarWidth = MaxBottomBarWidth,
            isCompact = widthClass == DaymarkWindowWidthClass.COMPACT,
        )
    }
}

@Composable
fun rememberDaymarkLayoutSpec(): DaymarkLayoutSpec {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    return remember(screenWidthDp) {
        DaymarkLayoutTokens.specForWidth(screenWidthDp)
    }
}

fun Modifier.daymarkReadableContentWidth(
    maxWidth: Dp = DaymarkLayoutTokens.MaxContentWidth,
): Modifier = this
    .fillMaxWidth()
    .widthIn(max = maxWidth)

object DaymarkRadii {
    val Xs = 8.dp
    val Sm = 12.dp
    val Md = 16.dp
    val Lg = 20.dp
    val Xl = 24.dp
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
    val ProgressBarHeight = 8.dp
    val DividerAlpha = 0.45f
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
