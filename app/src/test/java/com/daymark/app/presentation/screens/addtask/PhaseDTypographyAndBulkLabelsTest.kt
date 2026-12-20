package com.daymark.app.presentation.screens.addtask

import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.presentation.theme.DaymarkCountdownTextStyle
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkNumericStatStyle
import com.daymark.app.presentation.theme.DaymarkTypography
import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhaseDTypographyAndBulkLabelsTest {

    @Test
    fun `effective recurrence labels display full configuration clearly`() {
        assertEquals("Once", formatEffectiveRecurrenceLabel(RecurrenceFrequency.NONE, emptySet(), 1, false))
        assertEquals("Daily", formatEffectiveRecurrenceLabel(RecurrenceFrequency.DAILY, emptySet(), 1, false))
        assertEquals(
            "Weekly (Mon, Wed)",
            formatEffectiveRecurrenceLabel(RecurrenceFrequency.WEEKLY, setOf(DayOfWeek.WEDNESDAY, DayOfWeek.MONDAY), 1, false),
        )
        assertEquals(
            "Monthly (Day 15)",
            formatEffectiveRecurrenceLabel(RecurrenceFrequency.MONTHLY, emptySet(), 15, false),
        )
        assertEquals(
            "Monthly (Last day)",
            formatEffectiveRecurrenceLabel(RecurrenceFrequency.MONTHLY, emptySet(), 15, true),
        )
    }

    @Test
    fun `material 3 typography scale and tabular numerals are configured`() {
        val t = DaymarkTypography
        listOf(
            t.displayLarge, t.displayMedium, t.displaySmall,
            t.headlineLarge, t.headlineMedium, t.headlineSmall,
            t.titleLarge, t.titleMedium, t.titleSmall,
            t.bodyLarge, t.bodyMedium, t.bodySmall,
            t.labelLarge, t.labelMedium, t.labelSmall,
        ).forEach { style ->
            assertTrue("Font size must be positive", style.fontSize.value > 0f)
            assertTrue("Line height must exceed font size", style.lineHeight.value > style.fontSize.value)
        }
        assertEquals("tnum", DaymarkMonoTextStyle.fontFeatureSettings)
        assertEquals("tnum", DaymarkCountdownTextStyle.fontFeatureSettings)
        assertEquals("tnum", DaymarkNumericStatStyle.fontFeatureSettings)
    }

    @Test
    fun `bulk cap constant is strictly 50`() {
        assertEquals(50, MAX_BULK_TASKS)
    }
}
