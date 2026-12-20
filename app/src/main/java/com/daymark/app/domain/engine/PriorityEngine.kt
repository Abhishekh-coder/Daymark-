package com.daymark.app.domain.engine

import com.daymark.app.domain.model.TaskOccurrence
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

data class RankedTaskSections(
    val overdue: List<TaskOccurrence>,
    val today: List<TaskOccurrence>,
    val upcoming: List<TaskOccurrence>,
    val completedToday: List<TaskOccurrence>,
    val scheduledTodayCount: Int,
    val completedTodayCount: Int,
    val pendingTodayCount: Int,
    val overdueCount: Int,
    val todayCompletionPercent: Int,
)

/**
 * Pure Kotlin domain engine responsible exclusively for deterministic priority ranking
 * within task sections based on the four Eisenhower Matrix categories and tie-breakers.
 */
@Singleton
class PriorityEngine @Inject constructor() {

    val taskComparator: Comparator<TaskOccurrence> = compareBy<TaskOccurrence>(
        { it.priority.sortRank },
        { it.dueDateLocal },
        { it.dueTimeLocal == null },
        { it.dueTimeLocal ?: LocalTime.MAX },
        { it.createdAtEpochMs },
        { it.id },
    )

    val completedTaskComparator: Comparator<TaskOccurrence> = compareByDescending<TaskOccurrence> {
        it.completedAtEpochMs ?: Long.MIN_VALUE
    }.then(taskComparator)

    fun sortTasks(tasks: List<TaskOccurrence>): List<TaskOccurrence> =
        tasks.sortedWith(taskComparator)

    fun sortCompletedTasks(tasks: List<TaskOccurrence>): List<TaskOccurrence> =
        tasks.sortedWith(completedTaskComparator)

    fun rankSections(classified: ClassifiedTaskSections): RankedTaskSections =
        RankedTaskSections(
            overdue = sortTasks(classified.overdue),
            today = sortTasks(classified.today),
            upcoming = sortTasks(classified.upcoming),
            completedToday = sortCompletedTasks(classified.completedToday),
            scheduledTodayCount = classified.scheduledTodayCount,
            completedTodayCount = classified.completedTodayCount,
            pendingTodayCount = classified.pendingTodayCount,
            overdueCount = classified.overdueCount,
            todayCompletionPercent = classified.todayCompletionPercent,
        )
}
