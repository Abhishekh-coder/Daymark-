package com.daymark.app.presentation.motion

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DaymarkMotionTest {

    @Test
    fun motionTokens_durationsStayWithinQuietMotionBudgets() {
        assertTrue(DaymarkMotionTokens.DURATION_MICRO in 80..120)
        assertTrue(DaymarkMotionTokens.DURATION_SMALL in 120..180)
        assertTrue(DaymarkMotionTokens.DURATION_STANDARD in 180..240)
        assertTrue(DaymarkMotionTokens.DURATION_SCREEN in 240..320)
        assertTrue(DaymarkMotionTokens.DURATION_MODAL_ENTER in 220..300)
        assertTrue(DaymarkMotionTokens.DURATION_CELEBRATION in 350..500)
    }

    @Test
    fun specs_returnSnapWhenReducedMotionIsEnabledAndAnimatedSpecsOtherwise() {
        assertTrue(DaymarkMotionTokens.specMicro<Float>(true) is SnapSpec)
        assertTrue(DaymarkMotionTokens.specSmall<Float>(true) is SnapSpec)
        assertTrue(DaymarkMotionTokens.specStandard<Float>(true) is SnapSpec)
        assertTrue(DaymarkMotionTokens.specEnter<Float>(true) is SnapSpec)
        assertTrue(DaymarkMotionTokens.specExit<Float>(true) is SnapSpec)
        assertTrue(DaymarkMotionTokens.specScreenEnter<Float>(true) is SnapSpec)
        assertTrue(DaymarkMotionTokens.specScreenPop<Float>(true) is SnapSpec)
        assertTrue(DaymarkMotionTokens.specCelebration<Float>(true) is SnapSpec)
        assertTrue(DaymarkMotionTokens.springItemPlacement(true) is SnapSpec)
        assertTrue(DaymarkMotionTokens.springSubtleFloat(true) is SnapSpec)

        assertTrue(DaymarkMotionTokens.specMicro<Float>(false) is TweenSpec)
        assertTrue(DaymarkMotionTokens.specStandard<Float>(false) is TweenSpec)
        assertTrue(DaymarkMotionTokens.springItemPlacement(false) is SpringSpec)
        assertTrue(DaymarkMotionTokens.springSubtleFloat(false) is SpringSpec)
    }

    @Test
    fun navigationMotion_computesDirectionalTabSignAndCollapsesUnderReducedMotion() {
        assertEquals(1, DaymarkNavigationMotion.tabDirection("dashboard", "add_task"))
        assertEquals(1, DaymarkNavigationMotion.tabDirection("add_task", "settings"))
        assertEquals(-1, DaymarkNavigationMotion.tabDirection("settings", "dashboard"))
        assertEquals(0, DaymarkNavigationMotion.tabDirection("dashboard", "dashboard"))
        assertEquals(0, DaymarkNavigationMotion.tabDirection("dashboard", "upcoming"))

        assertEquals(EnterTransition.None, DaymarkNavigationMotion.tabEnter(1, reducedMotion = true))
        assertEquals(ExitTransition.None, DaymarkNavigationMotion.tabExit(1, reducedMotion = true))
        assertEquals(EnterTransition.None, DaymarkNavigationMotion.detailPushEnter(reducedMotion = true))
        assertEquals(ExitTransition.None, DaymarkNavigationMotion.detailPushExit(reducedMotion = true))
        assertEquals(EnterTransition.None, DaymarkNavigationMotion.detailPopEnter(reducedMotion = true))
        assertEquals(ExitTransition.None, DaymarkNavigationMotion.detailPopExit(reducedMotion = true))
        assertEquals(EnterTransition.None, DaymarkNavigationMotion.verticalModalPushEnter(reducedMotion = true))
        assertEquals(ExitTransition.None, DaymarkNavigationMotion.verticalModalPopExit(reducedMotion = true))
    }

    @Test
    fun readSystemReducedMotion_observesAnimatorAndTransitionScales() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
        assertFalse(readSystemReducedMotion(context))

        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertTrue(readSystemReducedMotion(context))

        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 0f)
        assertTrue(readSystemReducedMotion(context))

        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
        assertFalse(readSystemReducedMotion(context))
    }
}
