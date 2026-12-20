package com.daymark.app.presentation.screens.addtask

import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.usecase.CreateTasksBatchUseCase
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

const val MAX_BULK_TASKS: Int = CreateTasksBatchUseCase.MAX_BATCH_SIZE

enum class AddTaskMode(val label: String) {
    SINGLE("Single Task"),
    BULK("Bulk Add"),
}

enum class BulkAddStage(val index: Int, val shortTitle: String, val heading: String) {
    ENTER_TASKS(0, "Tasks", "Enter Task List"),
    DEFAULTS(1, "Defaults", "Shared Defaults"),
    REVIEW(2, "Review", "Review & Confirm"),
}

data class BulkTaskDraftItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String = "",
    // Nullable overrides: null inherits from BulkAddUiState shared defaults
    val priorityOverride: EisenhowerPriority? = null,
    val dueDateOverride: LocalDate? = null,
    val dueTimeOverride: LocalTime? = null,
    val forceAllDayOverride: Boolean = false,
    val recurrenceFrequencyOverride: RecurrenceFrequency? = null,
    val selectedWeekdaysOverride: Set<DayOfWeek>? = null,
    val dayOfMonthOverride: Int? = null,
    val isLastDayOfMonthOverride: Boolean? = null,
    val reminderLeadTimeOverride: ReminderLeadTime? = null,
    val isExpanded: Boolean = false,
    val validationError: String? = null,
) {
    val hasAnyOverride: Boolean
        get() = priorityOverride != null ||
            dueDateOverride != null ||
            dueTimeOverride != null ||
            forceAllDayOverride ||
            recurrenceFrequencyOverride != null ||
            selectedWeekdaysOverride != null ||
            dayOfMonthOverride != null ||
            isLastDayOfMonthOverride != null ||
            reminderLeadTimeOverride != null
}

fun formatEffectiveRecurrenceLabel(
    frequency: RecurrenceFrequency,
    weekdays: Set<DayOfWeek>,
    dayOfMonth: Int,
    isLastDayOfMonth: Boolean,
): String = when (frequency) {
    RecurrenceFrequency.NONE -> "Once"
    RecurrenceFrequency.DAILY -> "Daily"
    RecurrenceFrequency.WEEKLY -> {
        val days = weekdays.sortedBy { it.value }
            .joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.US) }
        if (days.isBlank()) "Weekly" else "Weekly ($days)"
    }
    RecurrenceFrequency.MONTHLY -> if (isLastDayOfMonth) {
        "Monthly (Last day)"
    } else {
        "Monthly (Day $dayOfMonth)"
    }
}

data class BulkAddUiState(
    val currentStage: BulkAddStage = BulkAddStage.ENTER_TASKS,
    val rawMultilineInput: String = "",
    // Explicit shared defaults (never silently pre-assigned)
    val sharedPriority: EisenhowerPriority? = null,
    val sharedDueDate: LocalDate? = null,
    val sharedDueTime: LocalTime? = null,
    val sharedRepeatEnabled: Boolean = false,
    val sharedRecurrenceFrequency: RecurrenceFrequency = RecurrenceFrequency.NONE,
    val sharedSelectedWeekdays: Set<DayOfWeek> = emptySet(),
    val sharedDayOfMonth: Int = 1,
    val sharedIsLastDayOfMonth: Boolean = false,
    val sharedReminderEnabled: Boolean = false,
    val sharedReminderLeadTime: ReminderLeadTime = ReminderLeadTime.NONE,
    val items: List<BulkTaskDraftItem> = emptyList(),
    val stageError: String? = null,
    val isSaving: Boolean = false,
    val savedCount: Int? = null,
    val savedMessage: String? = null,
    val savedEventToken: Long = 0L,
) {
    val parsedLineCount: Int
        get() = BulkTaskParser.parseLines(rawMultilineInput).size
}

object BulkTaskParser {
    /**
     * Parses multiline text into individual draft items (one task per non-blank line).
     * Optional description can be supplied after `|` (e.g. `Buy milk | 2% carton`).
     * Duplicate titles are intentionally preserved and never silently merged.
     */
    fun parseLines(rawInput: String): List<BulkTaskDraftItem> =
        rawInput.replace("\r\n", "\n")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { line ->
                val parts = line.split('|', limit = 2)
                val title = parts[0].trim()
                val description = if (parts.size > 1) parts[1].trim() else ""
                BulkTaskDraftItem(
                    title = title,
                    description = description,
                    validationError = if (title.isEmpty()) "Title is required." else null,
                )
            }
            .toList()
}
