package com.daymark.app.presentation.screens.analytics

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.daymark.app.domain.engine.DailyPerformanceBar
import com.daymark.app.presentation.screens.progress.DailyProgressContent
import com.daymark.app.presentation.screens.progress.DailyProgressUiState
import com.daymark.app.presentation.screens.tracking.StrictTrackingAuditLogUi
import com.daymark.app.presentation.screens.tracking.StrictTrackingContent
import com.daymark.app.presentation.screens.tracking.StrictTrackingUiState
import com.daymark.app.presentation.theme.DaymarkTheme
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class AnalyticsScreensUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun dailyProgressScreen_displaysScheduledTodayMetricsChartsAndSummaries() {
        val today = LocalDate.of(2026, 12, 18)
        val bars = (6L downTo 0L).map { offset ->
            val date = today.minusDays(offset)
            DailyPerformanceBar(
                dateLocal = date,
                dayInitial = date.dayOfWeek.name.take(1),
                scheduledCount = if (offset == 0L) 4 else 2,
                completedCount = if (offset == 0L) 3 else 2,
                completionPercent = if (offset == 0L) 75 else 100,
                barFraction = if (offset == 0L) 0.75f else 1f,
                hasTasks = true,
                isToday = offset == 0L,
                isLow = false,
            )
        }
        val state = DailyProgressUiState(
            dateBadge = "Dec 18",
            todayCompletionPercent = 75,
            scheduledTodayCount = 4,
            completedTodayCount = 3,
            pendingTodayCount = 1,
            missedTodayCount = 0,
            sevenDayBars = bars,
            sevenDayAveragePercent = 94,
            weekRatioText = "11 / 12",
            weekCompletionPercent = 92,
            monthLabel = "DECEMBER",
            monthRatioText = "15 / 16",
            monthCompletionPercent = 94,
        )

        composeRule.setContent {
            DaymarkTheme {
                DailyProgressContent(state = state, onBack = {})
            }
        }

        composeRule.onNodeWithText("Daily Progress").assertIsDisplayed()
        composeRule.onNodeWithText("75%").assertIsDisplayed()
        composeRule.onNodeWithText("Scheduled Today").assertIsDisplayed()
        composeRule.onNodeWithText("Created Today").assertDoesNotExist()
        composeRule.onNodeWithText("Avg 94%").assertIsDisplayed()
        composeRule.onNodeWithText("11 / 12").assertIsDisplayed()
        composeRule.onNodeWithText("DECEMBER").assertIsDisplayed()
        composeRule.onNodeWithText("15 / 16").assertIsDisplayed()
    }

    @Test
    fun strictTrackingScreen_displaysOutcomeMetricsAndAuditRows() {
        val state = StrictTrackingUiState(
            onTimeCount = 12,
            onTimeSubtitle = "75.0% of total",
            completedLateCount = 3,
            completedLateSubtitle = "18.8% of total",
            currentlyMissedCount = 1,
            missedSubtitle = "6.3% · 2 logged",
            rescheduledEventsCount = 4,
            rescheduledSubtitle = "4 reschedule events",
            overallCompletionRateText = "93.8%",
            recentLogs = listOf(
                StrictTrackingAuditLogUi(
                    dateLabel = "Dec 17",
                    summary = "1 missed · 75%",
                    hasMisses = true,
                    hasLateOnly = false,
                ),
            ),
        )

        composeRule.setContent {
            DaymarkTheme {
                StrictTrackingContent(state = state, onBack = {})
            }
        }

        composeRule.onNodeWithText("Strict Tracking").assertIsDisplayed()
        composeRule.onNodeWithText("12").assertIsDisplayed()
        composeRule.onNodeWithText("75.0% of total").assertIsDisplayed()
        composeRule.onNodeWithText("6.3% · 2 logged").assertIsDisplayed()
        composeRule.onNodeWithText("93.8%").assertIsDisplayed()
        composeRule.onNodeWithText("Dec 17").assertIsDisplayed()
        composeRule.onNodeWithText("1 missed · 75%").assertIsDisplayed()
    }
}
