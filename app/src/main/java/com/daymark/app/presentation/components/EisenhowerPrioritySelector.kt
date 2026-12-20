package com.daymark.app.presentation.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.theme.LocalDaymarkColors

@Composable
fun priorityContainerColors(priority: EisenhowerPriority): Pair<Color, Color> {
    val semantic = LocalDaymarkColors.current
    return when (priority) {
        EisenhowerPriority.IMPORTANT_URGENT ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        EisenhowerPriority.IMPORTANT_NOT_URGENT ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        EisenhowerPriority.NOT_IMPORTANT_URGENT ->
            semantic.warningContainer to semantic.onWarningContainer
        EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT ->
            MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
fun PriorityBadge(
    priority: EisenhowerPriority,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalDaymarkColors.current
    val reducedMotion = com.daymark.app.presentation.motion.LocalReducedMotion.current
    val targetBg: Color
    val targetFg: Color
    when (priority) {
        EisenhowerPriority.IMPORTANT_URGENT -> {
            targetBg = MaterialTheme.colorScheme.errorContainer
            targetFg = MaterialTheme.colorScheme.onErrorContainer
        }
        EisenhowerPriority.IMPORTANT_NOT_URGENT -> {
            targetBg = MaterialTheme.colorScheme.secondaryContainer
            targetFg = MaterialTheme.colorScheme.onSecondaryContainer
        }
        EisenhowerPriority.NOT_IMPORTANT_URGENT -> {
            targetBg = semantic.warningContainer
            targetFg = semantic.onWarningContainer
        }
        EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT -> {
            targetBg = MaterialTheme.colorScheme.surfaceContainerHigh
            targetFg = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }
    val bg by androidx.compose.animation.animateColorAsState(
        targetValue = targetBg,
        animationSpec = com.daymark.app.presentation.motion.DaymarkMotionTokens.specSmall(reducedMotion),
        label = "priorityBadgeBg",
    )
    val fg by androidx.compose.animation.animateColorAsState(
        targetValue = targetFg,
        animationSpec = com.daymark.app.presentation.motion.DaymarkMotionTokens.specSmall(reducedMotion),
        label = "priorityBadgeFg",
    )
    androidx.compose.animation.AnimatedContent(
        targetState = priority.label,
        transitionSpec = {
            if (reducedMotion) {
                androidx.compose.animation.EnterTransition.None togetherWith
                    androidx.compose.animation.ExitTransition.None
            } else {
                androidx.compose.animation.fadeIn(
                    com.daymark.app.presentation.motion.DaymarkMotionTokens.specSmall(false),
                ) togetherWith androidx.compose.animation.fadeOut(
                    com.daymark.app.presentation.motion.DaymarkMotionTokens.specMicro(false),
                )
            }
        },
        modifier = modifier
            .background(bg, CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        label = "priorityBadgeLabel",
    ) { labelText ->
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
fun EisenhowerPrioritySelector(
    selectedPriority: EisenhowerPriority?,
    onPrioritySelected: (EisenhowerPriority) -> Unit,
    showSubtitles: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = com.daymark.app.presentation.motion.LocalReducedMotion.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
    ) {
        EisenhowerPriority.entries.forEach { priority ->
            val isSelected = priority == selectedPriority
            val borderColor by androidx.compose.animation.animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                animationSpec = com.daymark.app.presentation.motion.DaymarkMotionTokens.specSmall(reducedMotion),
                label = "priorityBorder_${priority.name}",
            )
            val border = BorderStroke(if (isSelected) 2.dp else 1.dp, borderColor)
            val targetBg = if (isSelected) {
                if (priority == EisenhowerPriority.IMPORTANT_URGENT) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                }
            } else {
                MaterialTheme.colorScheme.surfaceContainerLowest
            }
            val animatedBg by androidx.compose.animation.animateColorAsState(
                targetValue = targetBg,
                animationSpec = com.daymark.app.presentation.motion.DaymarkMotionTokens.specSmall(reducedMotion),
                label = "priorityBg_${priority.name}",
            )
            val interactionSource = androidx.compose.runtime.remember {
                androidx.compose.foundation.interaction.MutableInteractionSource()
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = animatedBg,
                border = border,
                modifier = Modifier
                    .fillMaxWidth()
                    .daymarkPressFeedback(
                        interactionSource = interactionSource,
                        pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
                    )
                    .clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                    ) { onPrioritySelected(priority) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    ) {
                        Text(
                            text = priority.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (showSubtitles) {
                            Text(
                                text = priority.subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Icon(
                        imageVector = if (isSelected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = if (isSelected) "Selected" else null,
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
