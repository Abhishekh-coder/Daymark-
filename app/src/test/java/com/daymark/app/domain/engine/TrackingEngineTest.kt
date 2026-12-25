package com.daymark.app.domain.engine

import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class TrackingEngineTest {

    private val zone = ZoneId.of("UTC")
    private val initialNow = ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, zone)
    private val timeProvider = FakeDaymarkTimeProvider(initialNow)
    private val classificationEngine = TaskClassificationEngine(timeProvider)
    private val trackingEngine = TrackingEngine(classificationEngine, timeProvider)

    @Test
    fun `detectNewlyMissedOccurrences marks expired timed and all-day tasks idempotently without deleting them`() {
        val dec10 = LocalDate.of(2026, 12, 10)
        val dec9 = LocalDate.of(2026, 12, 9)

        val timedExpired = TaskOccurrence(
            id = "timed-expired",
            title = "Morning Report",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = dec10,
            dueTimeLocal = LocalTime.of(10, 0),
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 1_000L,
        )
        val allDayYesterday = TaskOccurrence(
            id = "allday-yesterday",
            title = "Yesterday Chore",
            priority = EisenhowerPriority.NOT_IMPORTANT_URGENT,
            dueDateLocal = dec9,
            dueTimeLocal = null,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 1_000L,
        )
        val allDayTodayStillValid = TaskOccurrence(
            id = "allday-today",
            title = "Today Flexible",
            priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
            dueDateLocal = dec10,
            dueTimeLocal = null,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 1_000L,
        )
        val timedArchived = TaskOccurrence(
            id = "timed-archived",
            title = "Archived Task",
            priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT,
            dueDateLocal = dec9,
            dueTimeLocal = LocalTime.of(8, 0),
            isArchived = true,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 1_000L,
        )

        val createdEvents = listOf(timedExpired, allDayYesterday, allDayTodayStillValid, timedArchived).map {
            TaskEvent(
                id = "ev-create-${it.id}",
                occurrenceId = it.id,
                eventType = TaskEventType.CREATED,
                localDateKey = it.dueDateLocal,
                occurredAtEpochMs = 1_000L,
            )
        }

        val firstBatch = trackingEngine.detectNewlyMissedOccurrences(
            occurrences = listOf(timedExpired, allDayYesterday, allDayTodayStillValid, timedArchived),
            existingEvents = createdEvents,
            nowZoned = initialNow,
            nowEpochMs = initialNow.toInstant().toEpochMilli(),
        )

        assertEquals(1, firstBatch.updatedOccurrences.size)
        assertEquals(setOf("allday-yesterday"), firstBatch.updatedOccurrences.map { it.id }.toSet())
        assertTrue(firstBatch.updatedOccurrences.all { it.status == OccurrenceStatus.MISSED && it.wasEverOverdue })
        assertEquals(1, firstBatch.missedEvents.size)
        assertTrue(firstBatch.missedEvents.all { it.eventType == TaskEventType.MARKED_MISSED })

        // Repeated run against updated occurrences + recorded MARKED_MISSED events produces 0 updates & 0 duplicate events
        val secondPassOccurrences = listOf(
            timedExpired,
            firstBatch.updatedOccurrences[0],
            allDayTodayStillValid,
            timedArchived,
        )
        val secondBatch = trackingEngine.detectNewlyMissedOccurrences(
            occurrences = secondPassOccurrences,
            existingEvents = createdEvents + firstBatch.missedEvents,
            nowZoned = initialNow.plusHours(1),
            nowEpochMs = initialNow.plusHours(1).toInstant().toEpochMilli(),
        )
        assertTrue(secondBatch.updatedOccurrences.isEmpty())
        assertTrue(secondBatch.missedEvents.isEmpty())
    }

    @Test
    fun `rescheduled task that misses revised deadline receives a new MARKED_MISSED event for revised window`() {
        val dec10 = LocalDate.of(2026, 12, 10)
        val dec11 = LocalDate.of(2026, 12, 11)
        val firstMissNow = ZonedDateTime.of(dec11, LocalTime.of(0, 5), zone)
        val rescheduleEpoch = firstMissNow.plusMinutes(5).toInstant().toEpochMilli()
        val secondMissNow = ZonedDateTime.of(dec11.plusDays(1), LocalTime.of(0, 5), zone)

        val occAfterFirstMiss = TaskOccurrence(
            id = "resched-miss",
            title = "Pay Invoice",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = dec10,
            dueTimeLocal = LocalTime.of(10, 0),
            status = OccurrenceStatus.MISSED,
            wasEverOverdue = true,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = firstMissNow.toInstant().toEpochMilli(),
        )
        val occRescheduled = occAfterFirstMiss.copy(
            dueDateLocal = dec11,
            dueTimeLocal = LocalTime.of(15, 0),
            status = OccurrenceStatus.PENDING,
            updatedAtEpochMs = rescheduleEpoch,
        )

        val priorEvents = listOf(
            TaskEvent(
                id = "e1",
                occurrenceId = occRescheduled.id,
                eventType = TaskEventType.CREATED,
                localDateKey = dec10,
                occurredAtEpochMs = 1_000L,
            ),
            TaskEvent(
                id = "e2",
                occurrenceId = occRescheduled.id,
                eventType = TaskEventType.MARKED_MISSED,
                previousStateJson = "PENDING|2026-12-10|10:00",
                newStateJson = "2026-12-10|10:00",
                localDateKey = dec11,
                occurredAtEpochMs = firstMissNow.toInstant().toEpochMilli(),
            ),
            TaskEvent(
                id = "e3",
                occurrenceId = occRescheduled.id,
                eventType = TaskEventType.RESCHEDULED,
                previousStateJson = "2026-12-10|10:00|MISSED",
                newStateJson = "2026-12-11|15:00|PENDING",
                localDateKey = dec11,
                occurredAtEpochMs = rescheduleEpoch,
            ),
        )

        val secondMissBatch = trackingEngine.detectNewlyMissedOccurrences(
            occurrences = listOf(occRescheduled),
            existingEvents = priorEvents,
            nowZoned = secondMissNow,
            nowEpochMs = secondMissNow.toInstant().toEpochMilli(),
        )
        assertEquals(1, secondMissBatch.updatedOccurrences.size)
        assertEquals(1, secondMissBatch.missedEvents.size)
        assertEquals("win:2:e3:2026-12-11|15:00", secondMissBatch.missedEvents.first().newStateJson)

        // Running again must not emit a duplicate for 15:00 window
        val thirdBatch = trackingEngine.detectNewlyMissedOccurrences(
            occurrences = secondMissBatch.updatedOccurrences,
            existingEvents = priorEvents + secondMissBatch.missedEvents,
            nowZoned = secondMissNow.plusMinutes(20),
            nowEpochMs = secondMissNow.plusMinutes(20).toInstant().toEpochMilli(),
        )
        assertTrue(thirdBatch.missedEvents.isEmpty())
    }

    @Test
    fun `rescheduling A to B and back to A creates 3 distinct missed window identities while keeping per-window idempotency`() {
        val dec10 = LocalDate.of(2026, 12, 10)
        val createdAt = ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        val occA1 = TaskOccurrence(
            id = "aba-task",
            title = "Cycle A-B-A",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = dec10,
            dueTimeLocal = LocalTime.of(10, 0),
            createdAtEpochMs = createdAt,
            updatedAtEpochMs = createdAt,
        )
        val events = mutableListOf(
            TaskEvent(
                id = "ev-create-1",
                occurrenceId = occA1.id,
                eventType = TaskEventType.CREATED,
                localDateKey = dec10,
                occurredAtEpochMs = createdAt,
            ),
        )

        // 1. Miss Deadline A (Dec 10 -> midnight rollover on Dec 11)
        val missANow = ZonedDateTime.of(2026, 12, 11, 0, 5, 0, 0, zone)
        val missABatch = trackingEngine.detectNewlyMissedOccurrences(
            occurrences = listOf(occA1),
            existingEvents = events,
            nowZoned = missANow,
            nowEpochMs = missANow.toInstant().toEpochMilli(),
        )
        assertEquals(1, missABatch.missedEvents.size)
        events.addAll(missABatch.missedEvents)
        // Repeated reconciliation in Window A -> 0 duplicates
        assertTrue(
            trackingEngine.detectNewlyMissedOccurrences(
                occurrences = missABatch.updatedOccurrences,
                existingEvents = events,
                nowZoned = missANow.plusMinutes(5),
                nowEpochMs = missANow.plusMinutes(5).toInstant().toEpochMilli(),
            ).missedEvents.isEmpty(),
        )

        // 2. Reschedule to Deadline B (Dec 11) & Miss B (midnight rollover Dec 12)
        val dec11 = LocalDate.of(2026, 12, 11)
        val reschedBEpoch = missANow.plusMinutes(10).toInstant().toEpochMilli()
        val occB = missABatch.updatedOccurrences.first().copy(
            dueDateLocal = dec11,
            dueTimeLocal = LocalTime.of(14, 0),
            status = OccurrenceStatus.PENDING,
            updatedAtEpochMs = reschedBEpoch,
        )
        events.add(
            TaskEvent(
                id = "ev-resched-b",
                occurrenceId = occB.id,
                eventType = TaskEventType.RESCHEDULED,
                previousStateJson = "2026-12-10|10:00|MISSED",
                newStateJson = "2026-12-11|14:00|PENDING",
                localDateKey = dec11,
                occurredAtEpochMs = reschedBEpoch,
            ),
        )
        val missBNow = ZonedDateTime.of(2026, 12, 12, 0, 5, 0, 0, zone)
        val missBBatch = trackingEngine.detectNewlyMissedOccurrences(
            occurrences = listOf(occB),
            existingEvents = events,
            nowZoned = missBNow,
            nowEpochMs = missBNow.toInstant().toEpochMilli(),
        )
        assertEquals(1, missBBatch.missedEvents.size)
        events.addAll(missBBatch.missedEvents)
        // Repeated reconciliation in Window B -> 0 duplicates
        assertTrue(
            trackingEngine.detectNewlyMissedOccurrences(
                occurrences = missBBatch.updatedOccurrences,
                existingEvents = events,
                nowZoned = missBNow.plusMinutes(5),
                nowEpochMs = missBNow.plusMinutes(5).toInstant().toEpochMilli(),
            ).missedEvents.isEmpty(),
        )

        // 3. Reschedule back to Deadline A's exact time (Dec 12 10:00 -> miss at Dec 13 midnight)
        val dec12 = LocalDate.of(2026, 12, 12)
        val reschedA2Epoch = missBNow.plusMinutes(10).toInstant().toEpochMilli()
        val occA2 = missBBatch.updatedOccurrences.first().copy(
            dueDateLocal = dec12,
            dueTimeLocal = LocalTime.of(10, 0),
            status = OccurrenceStatus.PENDING,
            updatedAtEpochMs = reschedA2Epoch,
        )
        events.add(
            TaskEvent(
                id = "ev-resched-a2",
                occurrenceId = occA2.id,
                eventType = TaskEventType.RESCHEDULED,
                previousStateJson = "2026-12-11|14:00|MISSED",
                newStateJson = "2026-12-12|10:00|PENDING",
                localDateKey = dec12,
                occurredAtEpochMs = reschedA2Epoch,
            ),
        )
        val missA2Now = ZonedDateTime.of(2026, 12, 13, 0, 5, 0, 0, zone)
        val missA2Batch = trackingEngine.detectNewlyMissedOccurrences(
            occurrences = listOf(occA2),
            existingEvents = events,
            nowZoned = missA2Now,
            nowEpochMs = missA2Now.toInstant().toEpochMilli(),
        )
        assertEquals(1, missA2Batch.missedEvents.size)
        events.addAll(missA2Batch.missedEvents)
        // Repeated reconciliation in Window A2 -> 0 duplicates
        assertTrue(
            trackingEngine.detectNewlyMissedOccurrences(
                occurrences = missA2Batch.updatedOccurrences,
                existingEvents = events,
                nowZoned = missA2Now.plusMinutes(5),
                nowEpochMs = missA2Now.plusMinutes(5).toInstant().toEpochMilli(),
            ).missedEvents.isEmpty(),
        )

        val missedEvents = events.filter { it.eventType == TaskEventType.MARKED_MISSED }
        val rescheduledEvents = events.filter { it.eventType == TaskEventType.RESCHEDULED }
        assertEquals(3, missedEvents.size)
        assertEquals(2, rescheduledEvents.size)
        assertEquals(3, missedEvents.map { it.newStateJson }.distinct().size)
        assertTrue(missedEvents[0].newStateJson!!.startsWith("win:1:ev-create-1:"))
        assertTrue(missedEvents[1].newStateJson!!.startsWith("win:2:ev-resched-b:"))
        assertTrue(missedEvents[2].newStateJson!!.startsWith("win:3:ev-resched-a2:"))
    }

    @Test
    fun `archived pending task before deadline is excluded while archived and rebuilding closed snapshots is deterministic`() {
        val dec10 = LocalDate.of(2026, 12, 10)
        val archivedBeforeDeadline = TaskOccurrence(
            id = "arch-before",
            title = "Archived Before Deadline",
            priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
            dueDateLocal = dec10,
            dueTimeLocal = LocalTime.of(17, 0),
            status = OccurrenceStatus.PENDING,
            isArchived = true,
            archivedAtEpochMs = ZonedDateTime.of(2026, 12, 10, 11, 0, 0, 0, zone).toInstant().toEpochMilli(),
            preArchiveStatus = OccurrenceStatus.PENDING,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 2_000L,
        )

        val afterMidnight = ZonedDateTime.of(2026, 12, 11, 8, 0, 0, 0, zone)
        // Rollover ignores archived pending tasks
        assertTrue(
            trackingEngine.detectNewlyMissedOccurrences(
                occurrences = listOf(archivedBeforeDeadline),
                existingEvents = emptyList(),
                nowZoned = afterMidnight,
                nowEpochMs = afterMidnight.toInstant().toEpochMilli(),
            ).updatedOccurrences.isEmpty(),
        )
        // Snapshot & Strict Tracking both exclude pre-deadline archived task consistently
        val snap = trackingEngine.buildDailySnapshot(
            dateLocal = dec10,
            occurrencesIncludingArchived = listOf(archivedBeforeDeadline),
            allEvents = emptyList(),
            nowZoned = afterMidnight,
            nowEpochMs = afterMidnight.toInstant().toEpochMilli(),
        )
        assertEquals(0, snap.scheduledCount)
        assertEquals(0, snap.pendingEndOfDayCount)
        assertEquals(0, snap.missedCount)
        assertEquals(0f, snap.completionRatePercent, 0.001f)

        val strict = trackingEngine.computeStrictTrackingSummary(
            occurrencesIncludingArchived = listOf(archivedBeforeDeadline),
            allEvents = emptyList(),
            snapshots = listOf(snap),
            nowZoned = afterMidnight,
        )
        assertEquals(0, strict.currentlyMissedCount)
        assertEquals(0, strict.accountableTotal)
    }

    @Test
    fun `buildDailySnapshot includes archived historical tasks and handles zero-task days safely`() {
        val dec10 = LocalDate.of(2026, 12, 10)
        val dec11 = LocalDate.of(2026, 12, 11)

        val archivedDone = TaskOccurrence(
            id = "arch-done",
            title = "Archived Complete",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = dec10,
            dueTimeLocal = LocalTime.of(9, 0),
            status = OccurrenceStatus.COMPLETED_ON_TIME,
            isArchived = true,
            archivedAtEpochMs = 5_000L,
            preArchiveStatus = OccurrenceStatus.COMPLETED_ON_TIME,
            completedAtEpochMs = 4_000L,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 5_000L,
        )
        val lateDone = TaskOccurrence(
            id = "late-done",
            title = "Late Complete",
            priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
            dueDateLocal = dec10,
            dueTimeLocal = LocalTime.of(9, 0),
            status = OccurrenceStatus.COMPLETED_LATE,
            completedAtEpochMs = 6_000L,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 6_000L,
        )
        val activeMissed = TaskOccurrence(
            id = "missed",
            title = "Missed Task",
            priority = EisenhowerPriority.NOT_IMPORTANT_URGENT,
            dueDateLocal = dec10,
            dueTimeLocal = LocalTime.of(9, 0),
            status = OccurrenceStatus.MISSED,
            wasEverOverdue = true,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 6_000L,
        )

        val events = listOf(
            TaskEvent(
                id = "ev-r",
                occurrenceId = "late-done",
                eventType = TaskEventType.RESCHEDULED,
                localDateKey = dec10,
                occurredAtEpochMs = 2_000L,
            ),
        )

        val snapDec10 = trackingEngine.buildDailySnapshot(
            dateLocal = dec10,
            occurrencesIncludingArchived = listOf(archivedDone, lateDone, activeMissed),
            allEvents = events,
            nowZoned = initialNow,
            nowEpochMs = 7_000L,
        )
        assertEquals(3, snapDec10.scheduledCount)
        assertEquals(1, snapDec10.completedOnTimeCount)
        assertEquals(1, snapDec10.completedLateCount)
        assertEquals(1, snapDec10.missedCount)
        assertEquals(1, snapDec10.rescheduledCount)
        assertEquals(0, snapDec10.pendingEndOfDayCount)
        assertEquals((2f / 3f) * 100f, snapDec10.completionRatePercent, 0.01f)

        // Zero-task day produces 0f with no division by zero
        val snapEmpty = trackingEngine.buildDailySnapshot(
            dateLocal = dec11,
            occurrencesIncludingArchived = listOf(archivedDone),
            allEvents = events,
            nowZoned = initialNow,
            nowEpochMs = 7_000L,
        )
        assertEquals(0, snapEmpty.scheduledCount)
        assertEquals(0f, snapEmpty.completionRatePercent, 0.001f)
    }
}
