package com.daymark.app.domain.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

enum class EisenhowerPriority(
    val label: String,
    val subtitle: String,
    val sortRank: Int,
) {
    IMPORTANT_URGENT(
        label = "Important + Urgent",
        subtitle = "Do first — critical deadline",
        sortRank = 1,
    ),
    IMPORTANT_NOT_URGENT(
        label = "Important + Not Urgent",
        subtitle = "Schedule — long-term value",
        sortRank = 2,
    ),
    NOT_IMPORTANT_URGENT(
        label = "Not Important + Urgent",
        subtitle = "Quick handle — time-sensitive",
        sortRank = 3,
    ),
    NOT_IMPORTANT_NOT_URGENT(
        label = "Not Important + Not Urgent",
        subtitle = "Defer — low urgency",
        sortRank = 4,
    ),
}

enum class TaskSection {
    OVERDUE,
    TODAY,
    UPCOMING,
    COMPLETED,
    ARCHIVED,
}

enum class RecurrenceFrequency(val label: String) {
    NONE("Does not repeat (One-time task)"),
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
}

enum class RecurringEditScope(val label: String) {
    THIS_OCCURRENCE("This occurrence only"),
    THIS_AND_FUTURE("This and future occurrences"),
    ENTIRE_SERIES("Entire recurring series"),
}

enum class RecurringDeleteScope(val label: String, val description: String) {
    THIS_OCCURRENCE(
        label = "Delete this occurrence",
        description = "Removes only this scheduled instance. Other occurrences in the series stay unchanged.",
    ),
    THIS_AND_FUTURE(
        label = "Delete this and future occurrences",
        description = "Removes this and upcoming pending occurrences and stops future generation from this date. Past history is kept.",
    ),
    ENTIRE_SERIES(
        label = "Delete entire series",
        description = "Removes the recurring series and all associated occurrences, history, and reminders so nothing regenerates.",
    ),
}

enum class ReminderLeadTime(val label: String, val minutesBefore: Long?) {
    NONE("None", null),
    AT_DUE_TIME("At due time", 0L),
    FIFTEEN_MINUTES("15 minutes before due time", 15L),
    THIRTY_MINUTES("30 minutes before due time", 30L),
    ONE_HOUR("1 hour before due time", 60L),
    MORNING_OF("Morning of due date (08:30)", null),
}

enum class ThemeMode(val label: String, val description: String) {
    LIGHT("Light", "Crisp stone & cobalt ink"),
    DARK("Dark", "Deep slate for low-light focus"),
    SYSTEM("System Default", "Follows Android display setting"),
    MONOCHROME("Black & White", "Distraction-free monochrome mode"),
}

data class TaskItem(
    val id: String,
    val title: String,
    val description: String = "",
    val priority: EisenhowerPriority,
    val dueDate: LocalDate,
    val startTime: LocalTime? = null,
    val endTime: LocalTime? = null,
    val dueTime: LocalTime? = null,
    val section: TaskSection,
    val recurrenceFrequency: RecurrenceFrequency = RecurrenceFrequency.NONE,
    val recurrenceInterval: Int = 1,
    val selectedWeekdays: Set<DayOfWeek> = setOf(DayOfWeek.THURSDAY),
    val dayOfMonth: Int = 10,
    val isLastDayOfMonth: Boolean = false,
    val reminderLeadTime: ReminderLeadTime = ReminderLeadTime.NONE,
    val completedAtLabel: String? = null,
    val isRecurringOccurrence: Boolean = false,
    val completedLate: Boolean = false,
    val seriesId: String? = null,
    val rootSeriesId: String? = null,
)

data class ArchivedTaskItem(
    val id: String,
    val title: String,
    val originalDateLabel: String,
    val outcomeLabel: String,
    val priority: EisenhowerPriority,
    val seriesId: String? = null,
    val isRecurringOccurrence: Boolean = false,
)
