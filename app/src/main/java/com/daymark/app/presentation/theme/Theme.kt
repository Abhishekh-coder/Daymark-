package com.daymark.app.presentation.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import kotlin.math.hypot

@Immutable
data class DaymarkSemanticColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val surfaceLowest: Color,
    val surfaceLow: Color,
    val surfaceHigh: Color,
    val isMonochrome: Boolean = false,
)

private val LightSemanticColors = DaymarkSemanticColors(
    success = DaymarkSuccess,
    onSuccess = DaymarkOnSuccess,
    successContainer = DaymarkSuccessContainer,
    onSuccessContainer = DaymarkOnSuccessContainer,
    warning = DaymarkWarning,
    onWarning = DaymarkOnWarning,
    warningContainer = DaymarkWarningContainer,
    onWarningContainer = DaymarkOnWarningContainer,
    surfaceLowest = LightSurfaceContainerLowest,
    surfaceLow = LightSurfaceContainerLow,
    surfaceHigh = LightSurfaceContainerHigh,
)

private val DarkSemanticColors = DaymarkSemanticColors(
    success = Color(0xFF4ADE80),
    onSuccess = Color(0xFF052E16),
    successContainer = Color(0xFF123828),
    onSuccessContainer = Color(0xFFBBF7D0),
    warning = Color(0xFFFBBF24),
    onWarning = Color(0xFF451A03),
    warningContainer = Color(0xFF3F2A14),
    onWarningContainer = Color(0xFFFEF3C7),
    surfaceLowest = DarkSurfaceContainerLowest,
    surfaceLow = DarkSurfaceContainerLow,
    surfaceHigh = DarkSurfaceContainerHigh,
)

private val MonochromeSemanticColors = DaymarkSemanticColors(
    success = Color(0xFF171717),
    onSuccess = Color(0xFFFFFFFF),
    successContainer = Color(0xFFE5E5E5),
    onSuccessContainer = Color(0xFF171717),
    warning = Color(0xFF404040),
    onWarning = Color(0xFFFFFFFF),
    warningContainer = Color(0xFFEAEAEA),
    onWarningContainer = Color(0xFF171717),
    surfaceLowest = MonoSurfaceLowest,
    surfaceLow = MonoSurfaceLow,
    surfaceHigh = MonoSurfaceHigh,
    isMonochrome = true,
)

val LocalDaymarkColors = staticCompositionLocalOf { LightSemanticColors }

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    inverseSurface = LightInverseSurface,
    inverseOnSurface = LightInverseOnSurface,
    inversePrimary = LightInversePrimary,
    surfaceContainerLowest = LightSurfaceContainerLowest,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    inverseSurface = DarkInverseSurface,
    inverseOnSurface = DarkInverseOnSurface,
    inversePrimary = DarkInversePrimary,
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
)

private val MonochromeColorScheme = lightColorScheme(
    primary = MonoPrimary,
    onPrimary = MonoOnPrimary,
    primaryContainer = MonoPrimaryContainer,
    onPrimaryContainer = MonoOnPrimaryContainer,
    secondary = MonoSecondary,
    onSecondary = MonoOnSecondary,
    secondaryContainer = MonoSecondaryContainer,
    onSecondaryContainer = MonoOnSecondaryContainer,
    error = Color(0xFF111111),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFE5E5E5),
    onErrorContainer = Color(0xFF111111),
    background = MonoBackground,
    onBackground = MonoOnSurface,
    surface = MonoSurface,
    onSurface = MonoOnSurface,
    surfaceVariant = MonoSurfaceHigh,
    onSurfaceVariant = MonoOnSurfaceVariant,
    outline = MonoOutline,
    outlineVariant = MonoOutlineVariant,
    surfaceContainerLowest = MonoSurfaceLowest,
    surfaceContainerLow = MonoSurfaceLow,
    surfaceContainer = MonoSurfaceLow,
    surfaceContainerHigh = MonoSurfaceHigh,
    surfaceContainerHighest = MonoSurfaceHigh,
)

@Composable
fun DaymarkTheme(
    themeMode: ThemeMode = ThemeMode.LIGHT,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT, ThemeMode.MONOCHROME -> false
        ThemeMode.SYSTEM -> systemDark
    }

    val colorScheme = when {
        themeMode == ThemeMode.MONOCHROME -> MonochromeColorScheme
        useDark -> DarkColorScheme
        else -> LightColorScheme
    }

    val semanticColors = when {
        themeMode == ThemeMode.MONOCHROME -> MonochromeSemanticColors
        useDark -> DarkSemanticColors
        else -> LightSemanticColors
    }

    val reducedMotion = com.daymark.app.presentation.motion.LocalReducedMotion.current ||
        com.daymark.app.presentation.motion.rememberSystemReducedMotionEnabled()
    val animatedSemanticColors = com.daymark.app.presentation.motion.rememberAnimatedSemanticColors(
        target = semanticColors,
        reducedMotion = reducedMotion,
    )
    val animatedColorScheme = com.daymark.app.presentation.motion.rememberAnimatedColorScheme(
        target = colorScheme,
        reducedMotion = reducedMotion,
    )

    val themeKey = Triple(themeMode, useDark, colorScheme.surface)
    var lastThemeKey by remember { mutableStateOf(themeKey) }
    var revealFromColor by remember { mutableStateOf(colorScheme.surface) }
    val revealProgress = remember { Animatable(1f) }

    LaunchedEffect(themeKey, reducedMotion) {
        if (themeKey != lastThemeKey) {
            revealFromColor = lastThemeKey.third
            lastThemeKey = themeKey
            if (reducedMotion) {
                revealProgress.snapTo(1f)
            } else {
                revealProgress.snapTo(0f)
                revealProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = DaymarkMotionTokens.specCelebration(reducedMotion = false),
                )
            }
        }
    }

    CompositionLocalProvider(
        LocalDaymarkColors provides animatedSemanticColors,
        com.daymark.app.presentation.motion.LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = animatedColorScheme,
            typography = DaymarkTypography,
            shapes = DaymarkShapes,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                content()
                if (!reducedMotion && revealProgress.value < 1f) {
                    val p = revealProgress.value.coerceIn(0f, 1f)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height * 0.35f)
                        val maxRadius = hypot(size.width, size.height).coerceAtLeast(1f)
                        val currentRadius = (maxRadius * p).coerceAtLeast(1f)
                        val washAlpha = (1f - p) * 0.24f
                        drawRect(color = revealFromColor.copy(alpha = washAlpha * 0.45f))
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    revealFromColor.copy(alpha = washAlpha),
                                    Color.Transparent,
                                ),
                                center = center,
                                radius = currentRadius,
                            ),
                            center = center,
                            radius = currentRadius,
                        )
                    }
                }
            }
        }
    }
}
