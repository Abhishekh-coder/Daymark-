package com.daymark.app.domain.engine

import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.TaskOccurrence
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class PriorityEngineTest {

    private val engine = PriorityEngine()
    private val baseDate = LocalDate.of(2026, 12, 10)

    @Test
    fun `sorts all four Eisenhower categories strictly from rank 1 to 4`() {
        val input = listOf(
            task("p4", EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT),
            task("p2", EisenhowerPriority.IMPORTANT_NOT_URGENT),
            task("p3", EisenhowerPriority.NOT_IMPORTANT_URGENT),
            task("p1", EisenhowerPriority.IMPORTANT_URGENT),
        )

        val sorted = engine.sortTasks(input)
        assertEquals(listOf("p1", "p2", "p3", "p4"), sorted.map { it.id })
    }

    @Test
    fun `equal priorities sort by earlier due date then timed before null due time then creation timestamp`() {
        val input = listOf(
            task("later-date", EisenhowerPriority.IMPORTANT_URGENT, dueDate = baseDate.plusDays(1), dueTime = LocalTime.of(8, 0), createdAt = 1L),
            task("same-date-null-time", EisenhowerPriority.IMPORTANT_URGENT, dueDate = baseDate, dueTime = null, createdAt = 1L),
            task("same-date-later-time", EisenhowerPriority.IMPORTANT_URGENT, dueDate = baseDate, dueTime = LocalTime.of(17, 0), createdAt = 1L),
            task("same-time-created-2", EisenhowerPriority.IMPORTANT_URGENT, dueDate = baseDate, dueTime = LocalTime.of(9, 0), createdAt = 200L),
            task("same-time-created-1", EisenhowerPriority.IMPORTANT_URGENT, dueDate = baseDate, dueTime = LocalTime.of(9, 0), createdAt = 100L),
        )

        val sorted = engine.sortTasks(input)
        assertEquals(
            listOf(
                "same-time-created-1",
                "same-time-created-2",
                "same-date-later-time",
                "same-date-null-time",
                "later-date",
            ),
            sorted.map { it.id },
        )
    }

    @Test
    fun `stable deterministic ordering applies id tie-breaker when all previous keys are equal`() {
        val input = listOf(
            task("id-c", EisenhowerPriority.IMPORTANT_NOT_URGENT, dueDate = baseDate, dueTime = null, createdAt = 500L),
            task("id-a", EisenhowerPriority.IMPORTANT_NOT_URGENT, dueDate = baseDate, dueTime = null, createdAt = 500L),
            task("id-b", EisenhowerPriority.IMPORTANT_NOT_URGENT, dueDate = baseDate, dueTime = null, createdAt = 500L),
        )

        val sorted = engine.sortTasks(input)
        assertEquals(listOf("id-a", "id-b", "id-c"), sorted.map { it.id })
    }

    @Test
    fun `rankSections sorts each dashboard section independently without mixing sections`() {
        val classified = ClassifiedTaskSections(
            overdue = listOf(
                task("ov-low", EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT, dueDate = baseDate.minusDays(1)),
                task("ov-high", EisenhowerPriority.IMPORTANT_URGENT, dueDate = baseDate.minusDays(1)),
            ),
            today = listOf(
                task("td-3", EisenhowerPriority.NOT_IMPORTANT_URGENT, dueDate = baseDate),
                task("td-1", EisenhowerPriority.IMPORTANT_URGENT, dueDate = baseDate),
                task("td-2", EisenhowerPriority.IMPORTANT_NOT_URGENT, dueDate = baseDate),
            ),
            upcoming = listOf(
                task("up-2", EisenhowerPriority.IMPORTANT_NOT_URGENT, dueDate = baseDate.plusDays(1)),
                task("up-1", EisenhowerPriority.IMPORTANT_URGENT, dueDate = baseDate.plusDays(2)),
            ),
            completedToday = listOf(
                task("done-old", EisenhowerPriority.IMPORTANT_URGENT, status = OccurrenceStatus.COMPLETED_ON_TIME, completedAt = 1000L),
                task("done-new", EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT, status = OccurrenceStatus.COMPLETED_ON_TIME, completedAt = 2000L),
            ),
            scheduledTodayCount = 5,
            completedTodayCount = 2,
            pendingTodayCount = 3,
            overdueCount = 2,
            todayCompletionPercent = 40,
        )

        val ranked = engine.rankSections(classified)

        assertEquals(listOf("ov-high", "ov-low"), ranked.overdue.map { it.id })
        assertEquals(listOf("td-1", "td-2", "td-3"), ranked.today.map { it.id })
        assertEquals(listOf("up-1", "up-2"), ranked.upcoming.map { it.id })
        assertEquals(listOf("done-new", "done-old"), ranked.completedToday.map { it.id })
        assertEquals(5, ranked.scheduledTodayCount)
        assertEquals(40, ranked.todayCompletionPercent)
    }

    private fun task(
        id: String,
        priority: EisenhowerPriority,
        dueDate: LocalDate = baseDate,
        dueTime: LocalTime? = LocalTime.of(12, 0),
        createdAt: Long = 1000L,
        status: OccurrenceStatus = OccurrenceStatus.PENDING,
        completedAt: Long? = null,
    ) = TaskOccurrence(
        id = id,
        seriesId = null,
        occurrenceDateLocal = null,
        title = "Task $id",
        priority = priority,
        dueDateLocal = dueDate,
        dueTimeLocal = dueTime,
        status = status,
        completedAtEpochMs = completedAt,
        createdAtEpochMs = createdAt,
        updatedAtEpochMs = createdAt,
    )
}
