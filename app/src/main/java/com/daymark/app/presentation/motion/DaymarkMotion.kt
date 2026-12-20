package com.daymark.app.presentation.motion

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.daymark.app.presentation.theme.DaymarkSemanticColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Daymark "Quiet Motion" centralized specification.
 *
 * All durations, easing curves, scale factors, directional navigation specs, and
 * reduced-motion helpers live here so every screen and component moves as one family.
 */
object DaymarkMotionTokens {
    // Duration tiers (ms)
    const val DURATION_MICRO = 100          // 80–120 ms: press & hover micro-feedback
    const val DURATION_SMALL = 160          // 120–180 ms: small state, toggle, exit fades
    const val DURATION_STANDARD = 220       // 180–240 ms: badges, progress, panels, modal enter
    const val DURATION_SCREEN = 260         // 240–320 ms: primary navigation & push transitions
    const val DURATION_SCREEN_POP = 220     // Responsive back navigation
    const val DURATION_MODAL_ENTER = 220    // 220–300 ms: modal & picker reveal
    const val DURATION_MODAL_EXIT = 160     // Clean dismiss
    const val DURATION_CELEBRATION = 380    // 350–500 ms: completion reveal & theme interpolation

    // Easing tokens
    val EaseStandard: Easing = FastOutSlowInEasing
    val EaseEnter: Easing = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1.0f)
    val EaseExit: Easing = CubicBezierEasing(0.4f, 0.0f, 1.0f, 1.0f)
    val EasePress: Easing = LinearOutSlowInEasing

    // Transform & displacement tokens
    const val BUTTON_PRESS_SCALE = 0.975f
    const val ICON_PRESS_SCALE = 0.91f
    const val CARD_PRESS_SCALE = 0.988f
    const val MODAL_INITIAL_SCALE = 0.96f
    const val MODAL_EXIT_SCALE = 0.98f
    const val ENTRANCE_OFFSET_DP = 10
    const val MENU_INITIAL_SCALE = 0.94f

    fun <T> specMicro(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(DURATION_MICRO, easing = EasePress)

    fun <T> specSmall(reducedMotion: Boolean, delayMillis: Int = 0): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(DURATION_SMALL, delayMillis = delayMillis, easing = EaseStandard)

    fun <T> specStandard(reducedMotion: Boolean, delayMillis: Int = 0): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(DURATION_STANDARD, delayMillis = delayMillis, easing = EaseStandard)

    fun <T> specEnter(
        reducedMotion: Boolean,
        durationMillis: Int = DURATION_STANDARD,
        delayMillis: Int = 0,
    ): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis, delayMillis = delayMillis, easing = EaseEnter)

    fun <T> specExit(
        reducedMotion: Boolean,
        durationMillis: Int = DURATION_SMALL,
    ): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis, easing = EaseExit)

    fun <T> specScreenEnter(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(DURATION_SCREEN, easing = EaseEnter)

    fun <T> specScreenPop(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(DURATION_SCREEN_POP, easing = EaseStandard)

    fun <T> specCelebration(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(DURATION_CELEBRATION, easing = EaseEnter)

    fun springItemPlacement(reducedMotion: Boolean): FiniteAnimationSpec<IntOffset> =
        if (reducedMotion) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow,
            )
        }

    fun springSubtleFloat(reducedMotion: Boolean): FiniteAnimationSpec<Float> =
        if (reducedMotion) {
            snap()
        } else {
            spring(
                dampingRatio = 0.86f,
                stiffness = Spring.StiffnessMedium,
            )
        }
}

val LocalReducedMotion = compositionLocalOf { false }

fun readSystemReducedMotion(context: Context): Boolean {
    return runCatching {
        val resolver = context.contentResolver
        val animatorScale = Settings.Global.getFloat(
            resolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        val transitionScale = Settings.Global.getFloat(
            resolver,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
            1f,
        )
        animatorScale <= 0f || transitionScale <= 0f
    }.getOrDefault(false)
}

@Composable
fun rememberSystemReducedMotionEnabled(): Boolean {
    if (LocalInspectionMode.current) return false
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var reduced by remember(context) { mutableStateOf(readSystemReducedMotion(context)) }

    DisposableEffect(context, lifecycleOwner) {
        val mainHandler = Handler(Looper.getMainLooper())
        val observer = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                reduced = readSystemReducedMotion(context)
            }
        }
        val resolver = context.contentResolver
        runCatching {
            resolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
                false,
                observer,
            )
            resolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.TRANSITION_ANIMATION_SCALE),
                false,
                observer,
            )
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                reduced = readSystemReducedMotion(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            runCatching { resolver.unregisterContentObserver(observer) }
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }
    return reduced
}

/**
 * Applies restrained scale press feedback and pointer-only hover feedback (mouse/trackpad/stylus)
 * without inducing extra recomposition on rest state.
 */
fun Modifier.daymarkPressFeedback(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = DaymarkMotionTokens.BUTTON_PRESS_SCALE,
    hoverScale: Float = 1.0f,
): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    val pressed by interactionSource.collectIsPressedAsState()
    val hovered by interactionSource.collectIsHoveredAsState()
    val targetScale = when {
        !enabled || reducedMotion -> 1f
        pressed -> pressedScale
        hovered -> hoverScale
        else -> 1f
    }
    val scaleState = animateFloatAsState(
        targetValue = targetScale,
        animationSpec = DaymarkMotionTokens.specMicro(reducedMotion),
        label = "daymarkPressScale",
    )
    graphicsLayer {
        val s = scaleState.value
        scaleX = s
        scaleY = s
    }
}

/**
 * Subtle tonal hover surface highlight that responds only to genuine pointer hover events.
 */
fun Modifier.daymarkPointerHoverOverlay(
    interactionSource: MutableInteractionSource,
    shape: Shape,
    hoverColor: Color = Color.Unspecified,
    enabled: Boolean = true,
): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    val hovered by interactionSource.collectIsHoveredAsState()
    val resolvedHover = if (hoverColor == Color.Unspecified) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
    } else {
        hoverColor
    }
    val overlayColor by animateColorAsState(
        targetValue = if (enabled && hovered) resolvedHover else Color.Transparent,
        animationSpec = DaymarkMotionTokens.specMicro(reducedMotion),
        label = "daymarkHoverOverlay",
    )
    clip(shape).background(overlayColor, shape)
}

/**
 * Subtle horizontal damped shake for invalid input / validation feedback (skipped under reduced motion).
 */
fun Modifier.daymarkValidationShake(
    errorSignal: Int,
): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val offsetX = remember { Animatable(0f) }

    LaunchedEffect(errorSignal, reducedMotion) {
        if (errorSignal <= 0 || reducedMotion) {
            offsetX.snapTo(0f)
        } else {
            val amplitudePx = with(density) { 6.dp.toPx() }
            val steps = listOf(-amplitudePx, amplitudePx, -amplitudePx * 0.6f, amplitudePx * 0.4f, 0f)
            steps.forEach { target ->
                offsetX.animateTo(
                    targetValue = target,
                    animationSpec = tween(durationMillis = 42, easing = DaymarkMotionTokens.EaseStandard),
                )
            }
        }
    }

    graphicsLayer {
        translationX = offsetX.value
    }
}

/**
 * Smooth screen-level entrance container: runs once per lifecycle/session toggle when [visible] turns true.
 */
@Composable
fun DaymarkStaggeredEntrance(
    visible: Boolean,
    delayMillis: Int = 0,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    val transitionState = remember { MutableTransitionState(reducedMotion || visible) }
    LaunchedEffect(visible, reducedMotion) {
        transitionState.targetState = if (reducedMotion) true else visible
    }

    AnimatedVisibility(
        visibleState = transitionState,
        modifier = modifier,
        enter = if (reducedMotion) {
            EnterTransition.None
        } else {
            fadeIn(DaymarkMotionTokens.specEnter(reducedMotion = false, delayMillis = delayMillis)) +
                slideInVertically(
                    animationSpec = DaymarkMotionTokens.specEnter(reducedMotion = false, delayMillis = delayMillis),
                    initialOffsetY = { it / 12 + DaymarkMotionTokens.ENTRANCE_OFFSET_DP },
                )
        },
        exit = if (reducedMotion) {
            ExitTransition.None
        } else {
            fadeOut(DaymarkMotionTokens.specExit(reducedMotion = false))
        },
    ) {
        content()
    }
}

/**
 * Shared retained-state animated modal wrapper for Daymark dialogs & sheets.
 * Preserves synchronous dismiss callbacks while animating enter (0.96 -> 1.0 + fade in 220ms)
 * and exit (1.0 -> 0.98 + fade out 160ms).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> DaymarkAnimatedModalHost(
    targetState: T?,
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable (state: T) -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    var retainedState by remember { mutableStateOf(targetState) }
    val visibilityState = remember { MutableTransitionState(false) }

    LaunchedEffect(targetState, reducedMotion) {
        if (targetState != null) {
            retainedState = targetState
            visibilityState.targetState = true
        } else {
            if (reducedMotion) {
                visibilityState.targetState = false
                retainedState = null
            } else {
                visibilityState.targetState = false
            }
        }
    }

    LaunchedEffect(visibilityState.isIdle, visibilityState.currentState, targetState) {
        if (targetState == null && visibilityState.isIdle && !visibilityState.currentState) {
            retainedState = null
        }
    }

    val active = retainedState ?: return
    BasicAlertDialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        AnimatedVisibility(
            visibleState = visibilityState,
            enter = if (reducedMotion) {
                EnterTransition.None
            } else {
                fadeIn(DaymarkMotionTokens.specEnter(reducedMotion = false, DaymarkMotionTokens.DURATION_MODAL_ENTER)) +
                    scaleIn(
                        initialScale = DaymarkMotionTokens.MODAL_INITIAL_SCALE,
                        animationSpec = DaymarkMotionTokens.specEnter(reducedMotion = false, DaymarkMotionTokens.DURATION_MODAL_ENTER),
                    )
            },
            exit = if (reducedMotion) {
                ExitTransition.None
            } else {
                fadeOut(DaymarkMotionTokens.specExit(reducedMotion = false, DaymarkMotionTokens.DURATION_MODAL_EXIT)) +
                    scaleOut(
                        targetScale = DaymarkMotionTokens.MODAL_EXIT_SCALE,
                        animationSpec = DaymarkMotionTokens.specExit(reducedMotion = false, DaymarkMotionTokens.DURATION_MODAL_EXIT),
                    )
            },
        ) {
            content(active)
        }
    }
}

/**
 * Simple boolean overload for DaymarkAnimatedModalHost.
 */
@Composable
fun DaymarkAnimatedModal(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    DaymarkAnimatedModalHost(
        targetState = if (visible) Unit else null,
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        content()
    }
}

/**
 * Directional navigation helpers for DaymarkNavGraph.
 */
object DaymarkNavigationMotion {
    fun tabDirection(fromRoute: String?, toRoute: String?): Int {
        val order = mapOf(
            "dashboard" to 0,
            "add_task" to 1,
            "settings" to 2,
        )
        val fromIdx = order[fromRoute]
        val toIdx = order[toRoute]
        return if (fromIdx != null && toIdx != null && fromIdx != toIdx) {
            if (toIdx > fromIdx) 1 else -1
        } else {
            0
        }
    }

    fun tabEnter(direction: Int, reducedMotion: Boolean): EnterTransition {
        if (reducedMotion) return EnterTransition.None
        val specFade = DaymarkMotionTokens.specEnter<Float>(false, DaymarkMotionTokens.DURATION_SCREEN)
        val specSlide = DaymarkMotionTokens.specEnter<IntOffset>(false, DaymarkMotionTokens.DURATION_SCREEN)
        return when {
            direction > 0 -> fadeIn(specFade) + slideInHorizontally(specSlide) { it / 6 }
            direction < 0 -> fadeIn(specFade) + slideInHorizontally(specSlide) { -it / 6 }
            else -> fadeIn(specFade) + scaleIn(initialScale = 0.985f, animationSpec = specFade)
        }
    }

    fun tabExit(direction: Int, reducedMotion: Boolean): ExitTransition {
        if (reducedMotion) return ExitTransition.None
        val specFade = DaymarkMotionTokens.specExit<Float>(false, DaymarkMotionTokens.DURATION_SMALL)
        val specSlide = DaymarkMotionTokens.specExit<IntOffset>(false, DaymarkMotionTokens.DURATION_SMALL)
        return when {
            direction > 0 -> fadeOut(specFade) + slideOutHorizontally(specSlide) { -it / 8 }
            direction < 0 -> fadeOut(specFade) + slideOutHorizontally(specSlide) { it / 8 }
            else -> fadeOut(specFade)
        }
    }

    fun detailPushEnter(reducedMotion: Boolean): EnterTransition {
        if (reducedMotion) return EnterTransition.None
        val fade = DaymarkMotionTokens.specEnter<Float>(false, DaymarkMotionTokens.DURATION_SCREEN)
        val slide = DaymarkMotionTokens.specEnter<IntOffset>(false, DaymarkMotionTokens.DURATION_SCREEN)
        return fadeIn(fade) + slideInHorizontally(slide) { it / 5 }
    }

    fun detailPushExit(reducedMotion: Boolean): ExitTransition {
        if (reducedMotion) return ExitTransition.None
        val fade = DaymarkMotionTokens.specExit<Float>(false, DaymarkMotionTokens.DURATION_SMALL)
        val slide = DaymarkMotionTokens.specExit<IntOffset>(false, DaymarkMotionTokens.DURATION_SCREEN)
        return fadeOut(fade) + slideOutHorizontally(slide) { -it / 10 }
    }

    fun detailPopEnter(reducedMotion: Boolean): EnterTransition {
        if (reducedMotion) return EnterTransition.None
        val fade = DaymarkMotionTokens.specEnter<Float>(false, DaymarkMotionTokens.DURATION_SCREEN_POP)
        val slide = DaymarkMotionTokens.specScreenPop<IntOffset>(false)
        return fadeIn(fade) + slideInHorizontally(slide) { -it / 10 }
    }

    fun detailPopExit(reducedMotion: Boolean): ExitTransition {
        if (reducedMotion) return ExitTransition.None
        val fade = DaymarkMotionTokens.specExit<Float>(false, DaymarkMotionTokens.DURATION_SCREEN_POP)
        val slide = DaymarkMotionTokens.specScreenPop<IntOffset>(false)
        return fadeOut(fade) + slideOutHorizontally(slide) { it / 4 }
    }

    fun verticalModalPushEnter(reducedMotion: Boolean): EnterTransition {
        if (reducedMotion) return EnterTransition.None
        val fade = DaymarkMotionTokens.specEnter<Float>(false, DaymarkMotionTokens.DURATION_SCREEN)
        val slide = DaymarkMotionTokens.specEnter<IntOffset>(false, DaymarkMotionTokens.DURATION_SCREEN)
        return fadeIn(fade) + slideInVertically(slide) { it / 12 }
    }

    fun verticalModalPopExit(reducedMotion: Boolean): ExitTransition {
        if (reducedMotion) return ExitTransition.None
        val fade = DaymarkMotionTokens.specExit<Float>(false, DaymarkMotionTokens.DURATION_SCREEN_POP)
        val slide = DaymarkMotionTokens.specScreenPop<IntOffset>(false)
        return fadeOut(fade) + slideOutVertically(slide) { it / 10 }
    }
}

/**
 * Reusable expandable panel wrapper with restrained enter & collapse.
 */
@Composable
fun DaymarkExpandableSection(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    AnimatedVisibility(
        visible = expanded,
        modifier = modifier.fillMaxWidth(),
        enter = if (reducedMotion) {
            EnterTransition.None
        } else {
            androidx.compose.animation.expandVertically(
                animationSpec = DaymarkMotionTokens.specEnter(false, DaymarkMotionTokens.DURATION_STANDARD),
            ) + fadeIn(DaymarkMotionTokens.specEnter(false, DaymarkMotionTokens.DURATION_STANDARD))
        },
        exit = if (reducedMotion) {
            ExitTransition.None
        } else {
            androidx.compose.animation.shrinkVertically(
                animationSpec = DaymarkMotionTokens.specExit(false, DaymarkMotionTokens.DURATION_SMALL),
            ) + fadeOut(DaymarkMotionTokens.specExit(false, DaymarkMotionTokens.DURATION_SMALL))
        },
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

/**
 * Reusable Material 3 dialog surface matching AlertDialog geometry for [DaymarkAnimatedModalHost].
 */
@Composable
fun DaymarkModalScaffold(
    title: @Composable () -> Unit,
    text: @Composable ColumnScope.() -> Unit,
    confirmButton: @Composable RowScope.() -> Unit,
    dismissButton: (@Composable RowScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
    footerContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            title()
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = text,
            )
            if (footerContent != null) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = footerContent,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
                ) {
                    if (dismissButton != null) {
                        dismissButton()
                    }
                    confirmButton()
                }
            }
        }
    }
}

@Composable
fun rememberAnimatedColorScheme(
    target: ColorScheme,
    reducedMotion: Boolean,
): ColorScheme {
    val spec = DaymarkMotionTokens.specStandard<Color>(reducedMotion)
    val primary by animateColorAsState(target.primary, spec, label = "themePrimary")
    val onPrimary by animateColorAsState(target.onPrimary, spec, label = "themeOnPrimary")
    val primaryContainer by animateColorAsState(target.primaryContainer, spec, label = "themePrimaryContainer")
    val onPrimaryContainer by animateColorAsState(target.onPrimaryContainer, spec, label = "themeOnPrimaryContainer")
    val secondary by animateColorAsState(target.secondary, spec, label = "themeSecondary")
    val onSecondary by animateColorAsState(target.onSecondary, spec, label = "themeOnSecondary")
    val secondaryContainer by animateColorAsState(target.secondaryContainer, spec, label = "themeSecondaryContainer")
    val onSecondaryContainer by animateColorAsState(target.onSecondaryContainer, spec, label = "themeOnSecondaryContainer")
    val error by animateColorAsState(target.error, spec, label = "themeError")
    val onError by animateColorAsState(target.onError, spec, label = "themeOnError")
    val errorContainer by animateColorAsState(target.errorContainer, spec, label = "themeErrorContainer")
    val onErrorContainer by animateColorAsState(target.onErrorContainer, spec, label = "themeOnErrorContainer")
    val background by animateColorAsState(target.background, spec, label = "themeBackground")
    val onBackground by animateColorAsState(target.onBackground, spec, label = "themeOnBackground")
    val surface by animateColorAsState(target.surface, spec, label = "themeSurface")
    val onSurface by animateColorAsState(target.onSurface, spec, label = "themeOnSurface")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, spec, label = "themeOnSurfaceVariant")
    val surfaceContainerLowest by animateColorAsState(target.surfaceContainerLowest, spec, label = "themeContainerLowest")
    val surfaceContainerLow by animateColorAsState(target.surfaceContainerLow, spec, label = "themeContainerLow")
    val surfaceContainer by animateColorAsState(target.surfaceContainer, spec, label = "themeContainer")
    val surfaceContainerHigh by animateColorAsState(target.surfaceContainerHigh, spec, label = "themeContainerHigh")
    val surfaceContainerHighest by animateColorAsState(target.surfaceContainerHighest, spec, label = "themeContainerHighest")
    val outline by animateColorAsState(target.outline, spec, label = "themeOutline")
    val outlineVariant by animateColorAsState(target.outlineVariant, spec, label = "themeOutlineVariant")

    return target.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        outline = outline,
        outlineVariant = outlineVariant,
    )
}

@Composable
fun rememberAnimatedSemanticColors(
    target: DaymarkSemanticColors,
    reducedMotion: Boolean,
): DaymarkSemanticColors {
    val spec = DaymarkMotionTokens.specStandard<Color>(reducedMotion)
    val success by animateColorAsState(target.success, spec, label = "semanticSuccess")
    val onSuccess by animateColorAsState(target.onSuccess, spec, label = "semanticOnSuccess")
    val successContainer by animateColorAsState(target.successContainer, spec, label = "semanticSuccessContainer")
    val onSuccessContainer by animateColorAsState(target.onSuccessContainer, spec, label = "semanticOnSuccessContainer")
    val warning by animateColorAsState(target.warning, spec, label = "semanticWarning")
    val onWarning by animateColorAsState(target.onWarning, spec, label = "semanticOnWarning")
    val warningContainer by animateColorAsState(target.warningContainer, spec, label = "semanticWarningContainer")
    val onWarningContainer by animateColorAsState(target.onWarningContainer, spec, label = "semanticOnWarningContainer")
    val surfaceLowest by animateColorAsState(target.surfaceLowest, spec, label = "semanticSurfaceLowest")
    val surfaceLow by animateColorAsState(target.surfaceLow, spec, label = "semanticSurfaceLow")
    val surfaceHigh by animateColorAsState(target.surfaceHigh, spec, label = "semanticSurfaceHigh")
    return DaymarkSemanticColors(
        success = success,
        onSuccess = onSuccess,
        successContainer = successContainer,
        onSuccessContainer = onSuccessContainer,
        warning = warning,
        onWarning = onWarning,
        warningContainer = warningContainer,
        onWarningContainer = onWarningContainer,
        surfaceLowest = surfaceLowest,
        surfaceLow = surfaceLow,
        surfaceHigh = surfaceHigh,
        isMonochrome = target.isMonochrome,
    )
}
