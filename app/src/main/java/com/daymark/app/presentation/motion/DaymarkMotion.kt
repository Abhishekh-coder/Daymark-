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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.daymark.app.presentation.theme.DaymarkSemanticColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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
    val tertiary by animateColorAsState(target.tertiary, spec, label = "themeTertiary")
    val onTertiary by animateColorAsState(target.onTertiary, spec, label = "themeOnTertiary")
    val tertiaryContainer by animateColorAsState(target.tertiaryContainer, spec, label = "themeTertiaryContainer")
    val onTertiaryContainer by animateColorAsState(target.onTertiaryContainer, spec, label = "themeOnTertiaryContainer")
    val error by animateColorAsState(target.error, spec, label = "themeError")
    val onError by animateColorAsState(target.onError, spec, label = "themeOnError")
    val errorContainer by animateColorAsState(target.errorContainer, spec, label = "themeErrorContainer")
    val onErrorContainer by animateColorAsState(target.onErrorContainer, spec, label = "themeOnErrorContainer")
    val background by animateColorAsState(target.background, spec, label = "themeBackground")
    val onBackground by animateColorAsState(target.onBackground, spec, label = "themeOnBackground")
    val surface by animateColorAsState(target.surface, spec, label = "themeSurface")
    val onSurface by animateColorAsState(target.onSurface, spec, label = "themeOnSurface")
    val surfaceVariant by animateColorAsState(target.surfaceVariant, spec, label = "themeSurfaceVariant")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, spec, label = "themeOnSurfaceVariant")
    val surfaceContainerLowest by animateColorAsState(target.surfaceContainerLowest, spec, label = "themeContainerLowest")
    val surfaceContainerLow by animateColorAsState(target.surfaceContainerLow, spec, label = "themeContainerLow")
    val surfaceContainer by animateColorAsState(target.surfaceContainer, spec, label = "themeContainer")
    val surfaceContainerHigh by animateColorAsState(target.surfaceContainerHigh, spec, label = "themeContainerHigh")
    val surfaceContainerHighest by animateColorAsState(target.surfaceContainerHighest, spec, label = "themeContainerHighest")
    val outline by animateColorAsState(target.outline, spec, label = "themeOutline")
    val outlineVariant by animateColorAsState(target.outlineVariant, spec, label = "themeOutlineVariant")
    val inverseSurface by animateColorAsState(target.inverseSurface, spec, label = "themeInverseSurface")
    val inverseOnSurface by animateColorAsState(target.inverseOnSurface, spec, label = "themeInverseOnSurface")
    val inversePrimary by animateColorAsState(target.inversePrimary, spec, label = "themeInversePrimary")

    return target.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        outline = outline,
        outlineVariant = outlineVariant,
        inverseSurface = inverseSurface,
        inverseOnSurface = inverseOnSurface,
        inversePrimary = inversePrimary,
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

/**
 * Sector 03: Skeleton placeholder block with smooth horizontal shimmer animation.
 * Falls back to a static surface block when [LocalReducedMotion] is enabled.
 */
@Composable
fun DaymarkSkeletonBlock(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
) {
    val reducedMotion = LocalReducedMotion.current
    val baseColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlightColor = MaterialTheme.colorScheme.surfaceContainerLowest

    if (reducedMotion) {
        Box(
            modifier = modifier
                .clip(shape)
                .background(baseColor, shape),
        )
        return
    }

    val transition = rememberInfiniteTransition(label = "daymarkSkeletonShimmer")
    val shimmerProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "daymarkSkeletonProgress",
    )

    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                val width = size.width.coerceAtLeast(1f)
                val startX = -width + (width * 2f) * shimmerProgress
                val brush = Brush.linearGradient(
                    colors = listOf(baseColor, highlightColor, baseColor),
                    start = Offset(startX, 0f),
                    end = Offset(startX + width * 0.85f, size.height * 0.25f),
                )
                drawRect(brush = brush)
            },
    )
}

/**
 * Sector 05: Vertical rubber-band overscroll modifier using [NestedScrollConnection] + [Animatable]
 * with spring snap-back at top and bottom scroll boundaries.
 */
fun Modifier.daymarkElasticOverscroll(
    enabled: Boolean = true,
    maxOverscrollDp: Dp = 44.dp,
): Modifier = composed {
    val reducedMotion = LocalReducedMotion.current
    if (!enabled || reducedMotion) return@composed this

    val density = LocalDensity.current
    val maxOverscrollPx = remember(density, maxOverscrollDp) {
        with(density) { maxOverscrollDp.toPx() }
    }
    val overscrollOffset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    val nestedScrollConnection = remember(maxOverscrollPx, scope) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val current = overscrollOffset.value
                if (source == NestedScrollSource.UserInput && current != 0f && (current * available.y) < 0f) {
                    val next = current + available.y * 0.5f
                    val clamped = if (current > 0f) next.coerceAtLeast(0f) else next.coerceAtMost(0f)
                    val consumedY = (clamped - current) / 0.5f
                    scope.launch { overscrollOffset.snapTo(clamped) }
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    val current = overscrollOffset.value
                    val resistance = 0.42f * (1f - (abs(current) / maxOverscrollPx).coerceIn(0f, 0.92f))
                    val target = (current + available.y * resistance).coerceIn(-maxOverscrollPx, maxOverscrollPx)
                    scope.launch { overscrollOffset.snapTo(target) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (overscrollOffset.value != 0f) {
                    overscrollOffset.animateTo(
                        targetValue = 0f,
                        animationSpec = DaymarkMotionTokens.springSubtleFloat(reducedMotion = false),
                    )
                }
                return Velocity.Zero
            }
        }
    }

    this
        .nestedScroll(nestedScrollConnection)
        .graphicsLayer {
            translationY = overscrollOffset.value
        }
}

/**
 * Sector 07: Press-and-hold confirmation pill button with progressive fill, subtle scale
 * compression, and haptic feedback on completion. Provides instant-click fallback and accessible
 * click semantics when [LocalReducedMotion] is enabled.
 */
@Composable
fun DaymarkHoldToConfirmButton(
    text: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    holdDurationMs: Long = 700L,
    containerColor: Color = MaterialTheme.colorScheme.errorContainer,
    contentColor: Color = MaterialTheme.colorScheme.onErrorContainer,
    enabled: Boolean = true,
) {
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val currentOnConfirm by rememberUpdatedState(onConfirm)
    val interactionSource = remember { MutableInteractionSource() }
    val progress = remember { Animatable(0f) }
    val scale = remember { Animatable(1f) }
    var confirmedThisPress by remember { mutableStateOf(false) }

    val baseModifier = modifier
        .heightIn(min = 40.dp)
        .clip(CircleShape)
        .graphicsLayer {
            val s = if (reducedMotion) 1f else scale.value
            scaleX = s
            scaleY = s
        }
        .semantics(mergeDescendants = true) {
            onClick(label = text) {
                if (enabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentOnConfirm()
                    true
                } else {
                    false
                }
            }
        }

    val interactiveModifier = if (reducedMotion) {
        baseModifier.clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = LocalIndication.current,
        ) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            currentOnConfirm()
        }
    } else {
        baseModifier.pointerInput(enabled, holdDurationMs) {
            if (!enabled) return@pointerInput
            coroutineScope {
                detectTapGestures(
                    onPress = {
                        confirmedThisPress = false
                        val scaleJob = launch {
                            scale.animateTo(
                                targetValue = 0.96f,
                                animationSpec = tween(
                                    durationMillis = DaymarkMotionTokens.DURATION_MICRO,
                                    easing = DaymarkMotionTokens.EasePress,
                                ),
                            )
                        }
                        val fillJob = launch {
                            progress.snapTo(0f)
                            progress.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = holdDurationMs.toInt().coerceAtLeast(100),
                                    easing = LinearEasing,
                                ),
                            )
                            if (!confirmedThisPress) {
                                confirmedThisPress = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                currentOnConfirm()
                            }
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            scaleJob.cancel()
                            if (!confirmedThisPress) {
                                fillJob.cancel()
                                launch {
                                    progress.animateTo(
                                        targetValue = 0f,
                                        animationSpec = tween(
                                            durationMillis = DaymarkMotionTokens.DURATION_SMALL,
                                            easing = DaymarkMotionTokens.EaseExit,
                                        ),
                                    )
                                }
                            } else {
                                launch { progress.snapTo(0f) }
                            }
                            launch {
                                scale.animateTo(
                                    targetValue = 1f,
                                    animationSpec = DaymarkMotionTokens.springSubtleFloat(reducedMotion = false),
                                )
                            }
                        }
                    },
                )
            }
        }
    }

    val effectiveAlpha = if (enabled) 1f else 0.48f
    Box(
        modifier = interactiveModifier.background(containerColor.copy(alpha = effectiveAlpha), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (!reducedMotion) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawBehind {
                        val fillWidth = size.width * progress.value.coerceIn(0f, 1f)
                        if (fillWidth > 0f) {
                            drawRect(
                                color = contentColor.copy(alpha = 0.20f),
                                size = Size(width = fillWidth, height = size.height),
                            )
                        }
                    },
            )
        }
        Text(
            text = text,
            color = contentColor.copy(alpha = effectiveAlpha),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(PaddingValues(horizontal = 20.dp, vertical = 10.dp)),
        )
    }
}

private data class DaymarkBurstParticle(
    val angleRad: Float,
    val speedFactor: Float,
    val radiusDp: Float,
    val isSparkRect: Boolean,
)

private val DaymarkBurstParticles: List<DaymarkBurstParticle> = List(10) { index ->
    val baseAngleDeg = index * 36f + if (index % 2 == 0) 9f else -7f
    DaymarkBurstParticle(
        angleRad = Math.toRadians(baseAngleDeg.toDouble()).toFloat(),
        speedFactor = 0.68f + (index % 4) * 0.14f,
        radiusDp = 2.2f + (index % 3) * 0.9f,
        isSparkRect = index % 2 == 1,
    )
}

/**
 * Sector 09: Lightweight 10-particle spark/confetti burst on [triggerKey] change, auto-disposed
 * once the animation completes. Skipped when [LocalReducedMotion] is enabled.
 */
@Composable
fun DaymarkParticleBurst(
    triggerKey: Any?,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val reducedMotion = LocalReducedMotion.current
    if (reducedMotion) return

    var active by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(triggerKey) {
        val shouldTrigger = triggerKey != null && triggerKey != false && triggerKey != 0
        if (!shouldTrigger) {
            active = false
            return@LaunchedEffect
        }
        active = true
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 520, easing = DaymarkMotionTokens.EaseEnter),
        )
        active = false
    }

    if (!active) return

    Canvas(modifier = modifier) {
        val p = progress.value.coerceIn(0f, 1f)
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxRadius = minOf(size.width, size.height).coerceAtLeast(48.dp.toPx()) * 0.65f
        val alpha = (1f - p).coerceIn(0f, 1f)
        val gravity = 12.dp.toPx() * p * p

        DaymarkBurstParticles.forEachIndexed { index, particle ->
            val distance = maxRadius * particle.speedFactor * p
            val x = center.x + cos(particle.angleRad) * distance
            val y = center.y + sin(particle.angleRad) * distance + gravity
            val particleColor = color.copy(alpha = alpha * if (index % 3 == 0) 0.78f else 1f)
            val radiusPx = particle.radiusDp.dp.toPx() * (1f - p * 0.35f)

            if (particle.isSparkRect) {
                val rectSize = radiusPx * 2f
                rotate(degrees = (p * 180f) + index * 24f, pivot = Offset(x, y)) {
                    drawRoundRect(
                        color = particleColor,
                        topLeft = Offset(x - rectSize / 2f, y - radiusPx * 0.55f),
                        size = Size(rectSize, radiusPx * 1.1f),
                        cornerRadius = CornerRadius(radiusPx * 0.4f, radiusPx * 0.4f),
                    )
                }
            } else {
                drawCircle(
                    color = particleColor,
                    radius = radiusPx,
                    center = Offset(x, y),
                )
            }
        }
    }
}
