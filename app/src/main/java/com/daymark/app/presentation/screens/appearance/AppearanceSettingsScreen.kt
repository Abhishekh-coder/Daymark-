package com.daymark.app.presentation.screens.appearance

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.SettingsBrightness
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkPointerHoverOverlay
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.DaymarkSpacing

@Composable
fun AppearanceSettingsScreen(
    selectedTheme: ThemeMode,
    onSelectTheme: (ThemeMode) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            DaymarkSubScreenHeader(
                title = "Appearance",
                onBackClick = onBack,
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(DaymarkSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterXs),
            ) {
                Text(
                    text = "THEME MODE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        val reducedMotion = LocalReducedMotion.current
                        ThemeMode.entries.forEachIndexed { index, mode ->
                            val selected = mode == selectedTheme
                            val icon = when (mode) {
                                ThemeMode.LIGHT -> Icons.Outlined.LightMode
                                ThemeMode.DARK -> Icons.Outlined.DarkMode
                                ThemeMode.SYSTEM -> Icons.Outlined.SettingsBrightness
                                ThemeMode.MONOCHROME -> Icons.Outlined.Contrast
                            }
                            val interactionSource = remember { MutableInteractionSource() }
                            val iconTint by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                animationSpec = DaymarkMotionTokens.specStandard(reducedMotion),
                                label = "themeIconTint_${mode.name}",
                            )
                            val iconScale by animateFloatAsState(
                                targetValue = if (selected && !reducedMotion) 1.08f else 1f,
                                animationSpec = DaymarkMotionTokens.springSubtleFloat(reducedMotion),
                                label = "themeIconScale_${mode.name}",
                            )
                            var wasSelected by remember { mutableStateOf(selected) }
                            val revealPulse = remember { Animatable(1f) }
                            LaunchedEffect(selected, reducedMotion) {
                                if (selected && !wasSelected && !reducedMotion) {
                                    revealPulse.snapTo(0f)
                                    revealPulse.animateTo(
                                        targetValue = 1f,
                                        animationSpec = DaymarkMotionTokens.specCelebration(reducedMotion = false),
                                    )
                                } else if (!selected) {
                                    revealPulse.snapTo(1f)
                                }
                                wasSelected = selected
                            }
                            val pulseColor = MaterialTheme.colorScheme.primary
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .drawBehind {
                                        val p = revealPulse.value
                                        if (!reducedMotion && p < 1f) {
                                            val radius = (size.width * 0.85f * p).coerceAtLeast(1f)
                                            val alpha = (1f - p) * 0.14f
                                            drawCircle(
                                                brush = Brush.radialGradient(
                                                    colors = listOf(
                                                        pulseColor.copy(alpha = alpha),
                                                        Color.Transparent,
                                                    ),
                                                    center = Offset(size.width * 0.15f, size.height / 2f),
                                                    radius = radius,
                                                ),
                                                center = Offset(size.width * 0.15f, size.height / 2f),
                                                radius = radius,
                                            )
                                        }
                                    }
                                    .daymarkPressFeedback(
                                        interactionSource = interactionSource,
                                        pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
                                    )
                                    .daymarkPointerHoverOverlay(
                                        interactionSource = interactionSource,
                                        shape = RectangleShape,
                                    )
                                    .clickable(
                                        interactionSource = interactionSource,
                                        indication = LocalIndication.current,
                                    ) { onSelectTheme(mode) }
                                    .padding(DaymarkSpacing.GutterMd),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = iconTint,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .graphicsLayer {
                                                scaleX = iconScale
                                                scaleY = iconScale
                                            },
                                    )
                                    Column {
                                        Text(
                                            text = mode.label,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = mode.description,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                RadioButton(
                                    selected = mode == selectedTheme,
                                    onClick = { onSelectTheme(mode) },
                                )
                            }
                            if (index < ThemeMode.entries.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            }
                        }
                    }
                }
            }
        }
    }
}
