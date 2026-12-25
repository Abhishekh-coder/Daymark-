package com.daymark.app.presentation.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.rememberDaymarkLayoutSpec

private data class BottomDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val PrimaryDestinations = listOf(
    BottomDestination(
        route = DaymarkRoute.Dashboard.route,
        label = "To-Do List",
        selectedIcon = Icons.Filled.Checklist,
        unselectedIcon = Icons.Outlined.Checklist,
    ),
    BottomDestination(
        route = DaymarkRoute.AddTask.route,
        label = "Add Task",
        selectedIcon = Icons.Filled.AddCircle,
        unselectedIcon = Icons.Outlined.AddCircleOutline,
    ),
    BottomDestination(
        route = DaymarkRoute.Settings.route,
        label = "Settings",
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
    ),
)

@Composable
fun DaymarkBottomBar(
    currentRoute: String?,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
    isDocked: Boolean = false,
) {
    val activeTopLevelRoute = when (currentRoute) {
        DaymarkRoute.Upcoming.route -> DaymarkRoute.Dashboard.route
        else -> currentRoute
    }
    val reducedMotion = LocalReducedMotion.current
    val layoutSpec = rememberDaymarkLayoutSpec()

    val dockOffsetY by animateDpAsState(
        targetValue = if (isDocked && !reducedMotion) 4.dp else 0.dp,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "bottomBarDockOffsetY",
    )
    val dockScale by animateFloatAsState(
        targetValue = if (isDocked && !reducedMotion) 0.985f else 1f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "bottomBarDockScale",
    )
    val dockShadowElevation by animateDpAsState(
        targetValue = if (isDocked) 5.dp else 10.dp,
        animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
        label = "bottomBarDockShadow",
    )

    val activeIndex = PrimaryDestinations.indexOfFirst { it.route == activeTopLevelRoute }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(
                horizontal = layoutSpec.horizontalGutter,
                vertical = if (layoutSpec.isCompact) 10.dp else 12.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = layoutSpec.maxBottomBarWidth)
                .graphicsLayer {
                    translationY = dockOffsetY.toPx()
                    scaleX = dockScale
                    scaleY = dockScale
                },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 4.dp,
            shadowElevation = dockShadowElevation,
        ) {
            val density = LocalDensity.current
            var rowWidthPx by remember { mutableIntStateOf(0) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (layoutSpec.isCompact) 4.dp else 6.dp,
                        vertical = 6.dp,
                    )
                    .height(IntrinsicSize.Min)
                    .onSizeChanged { rowWidthPx = it.width },
            ) {
                val tabWidth = with(density) { (rowWidthPx.toFloat() / PrimaryDestinations.size).toDp() }
                if (activeIndex >= 0 && rowWidthPx > 0) {
                    val indicatorOffset by animateDpAsState(
                        targetValue = tabWidth * activeIndex,
                        animationSpec = if (reducedMotion) {
                            snap()
                        } else {
                            spring(
                                dampingRatio = 0.82f,
                                stiffness = Spring.StiffnessMedium,
                            )
                        },
                        label = "navActivePillOffset",
                    )
                    Box(
                        modifier = Modifier
                            .offset(x = indicatorOffset)
                            .width(tabWidth)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrimaryDestinations.forEach { destination ->
                        val selected = activeTopLevelRoute == destination.route
                        val interactionSource = remember { MutableInteractionSource() }
                        val iconBounce = remember { Animatable(if (selected) 1.05f else 1.0f) }

                        LaunchedEffect(selected, reducedMotion) {
                            if (reducedMotion) {
                                iconBounce.snapTo(if (selected) 1.05f else 1.0f)
                            } else if (selected) {
                                iconBounce.animateTo(
                                    targetValue = 1.18f,
                                    animationSpec = DaymarkMotionTokens.specMicro(false),
                                )
                                iconBounce.animateTo(
                                    targetValue = 1.05f,
                                    animationSpec = spring(
                                        dampingRatio = 0.52f,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                )
                            } else {
                                iconBounce.animateTo(
                                    targetValue = 1.0f,
                                    animationSpec = DaymarkMotionTokens.specSmall(false),
                                )
                            }
                        }

                        val contentColor by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                            label = "navContent_${destination.route}",
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .daymarkPressFeedback(
                                    interactionSource = interactionSource,
                                    pressedScale = DaymarkMotionTokens.ICON_PRESS_SCALE,
                                )
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = LocalIndication.current,
                                    onClick = { onNavigate(destination.route) },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                modifier = Modifier.padding(
                                    horizontal = if (layoutSpec.isCompact) 4.dp else 8.dp,
                                    vertical = 8.dp,
                                ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                AnimatedContent(
                                    targetState = selected,
                                    transitionSpec = {
                                        if (reducedMotion) {
                                            EnterTransition.None togetherWith ExitTransition.None
                                        } else {
                                            fadeIn(DaymarkMotionTokens.specMicro(false)) togetherWith
                                                fadeOut(DaymarkMotionTokens.specMicro(false))
                                        }
                                    },
                                    label = "navIconCrossfade_${destination.route}",
                                ) { isSelected ->
                                    Icon(
                                        imageVector = if (isSelected) destination.selectedIcon else destination.unselectedIcon,
                                        contentDescription = destination.label,
                                        tint = contentColor,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .graphicsLayer {
                                                val s = iconBounce.value
                                                scaleX = s
                                                scaleY = s
                                            },
                                    )
                                }
                                Text(
                                    text = destination.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = contentColor,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
