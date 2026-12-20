package com.daymark.app.domain.usecase

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.RecurrenceRule
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskSeries
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.domain.repository.TaskRepository
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

sealed interface CreateTasksBatchResult {
    data class Success(
        val createdCount: Int,
        val createdOccurrenceIds: List<String>,
        val createdSeriesIds: List<String>,
        val scheduledReminderCount: Int,
        val failedReminderCount: Int,
    ) : CreateTasksBatchResult

    data class ValidationError(
        val itemErrors: Map<Int, String>,
        val message: String,
    ) : CreateTasksBatchResult

    data class TransactionFailure(
        val message: String,
    ) : CreateTasksBatchResult
}

private sealed interface PreparedBatchEntry {
    data class OneTime(
        val occurrence: TaskOccurrence,
        val reminder: Reminder?,
        val createdEvent: TaskEvent,
    ) : PreparedBatchEntry

    data class Recurring(
        val series: TaskSeries,
        val rule: RecurrenceRule,
        val occurrences: List<TaskOccurrence>,
        val reminders: List<Reminder>,
        val createdEvents: List<TaskEvent>,
    ) : PreparedBatchEntry
}

/**
 * Validates and persists a batch of tasks (one-time and/or independent recurring series)
 * inside a single atomic Room transaction. If any write throws, the entire batch rolls back.
 *
 * Reminder AlarmManager scheduling cannot participate in the Room transaction and therefore
 * runs strictly AFTER commit via [ReconcileRemindersUseCase], reporting honest counts of
 * scheduled vs. failed/blocked reminders.
 */
class CreateTasksBatchUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val recurrenceEngine: RecurrenceEngine,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
) {
    suspend operator fun invoke(inputs: List<CreateTaskInput>): CreateTasksBatchResult {
        if (inputs.isEmpty()) {
            return CreateTasksBatchResult.ValidationError(
                itemErrors = emptyMap(),
                message = "Add at least one task before creating.",
            )
        }
        if (inputs.size > MAX_BATCH_SIZE) {
            val excess = inputs.size - MAX_BATCH_SIZE
            return CreateTasksBatchResult.ValidationError(
                itemErrors = emptyMap(),
                message = "Bulk Add supports up to $MAX_BATCH_SIZE tasks per batch (you entered ${inputs.size}). Remove $excess task(s) or split into another batch.",
            )
        }

        // Validate every single entry up front before touching Room
        val itemErrors = linkedMapOf<Int, String>()
        inputs.forEachIndexed { index, input ->
            validateEntry(input)?.let { error ->
                itemErrors[index] = error
            }
        }
        if (itemErrors.isNotEmpty()) {
            val firstError = itemErrors.entries.first()
            return CreateTasksBatchResult.ValidationError(
                itemErrors = itemErrors,
                message = "Fix ${itemErrors.size} task(s) before saving (Task ${firstError.key + 1}: ${firstError.value}).",
            )
        }

        val nowEpoch = timeProvider.nowInstantEpochMs()
        val localToday = timeProvider.nowZoned().toLocalDate()
        val horizonEnd = recurrenceEngine.horizonEnd(localToday)

        val preparedEntries = ArrayList<PreparedBatchEntry>(inputs.size)
        val createdOccurrenceIds = mutableListOf<String>()
        val createdSeriesIds = mutableListOf<String>()
        val reminderOccurrenceIds = mutableListOf<String>()
        val reminderSeriesIds = mutableListOf<String>()
        val affectedDates = mutableSetOf<LocalDate>()

        for (input in inputs) {
            val trimmedTitle = input.title.trim()
            val trimmedDesc = input.description.trim()
            val isRecurring = input.recurrenceFrequency != RecurrenceFrequency.NONE
            val effectiveLeadTime = if (input.reminderEnabled) input.reminderLeadTime else ReminderLeadTime.NONE

            if (!isRecurring) {
                val occId = UUID.randomUUID().toString()
                val reminder = buildUnscheduledReminderIfNeeded(occId, effectiveLeadTime, nowEpoch)
                val occurrence = TaskOccurrence(
                    id = occId,
                    seriesId = null,
                    rootSeriesId = null,
                    occurrenceDateLocal = null,
                    title = trimmedTitle,
                    description = trimmedDesc,
                    priority = input.priority,
                    dueDateLocal = input.dueDateLocal,
                    startTimeLocal = input.startTimeLocal,
                    endTimeLocal = input.endTimeLocal,
                    dueTimeLocal = input.dueTimeLocal,
                    status = OccurrenceStatus.PENDING,
                    createdAtEpochMs = nowEpoch,
                    updatedAtEpochMs = nowEpoch,
                )
                val event = TaskEvent(
                    id = UUID.randomUUID().toString(),
                    occurrenceId = occId,
                    seriesId = null,
                    eventType = TaskEventType.CREATED,
                    previousStateJson = null,
                    newStateJson = OccurrenceStatus.PENDING.name,
                    localDateKey = localToday,
                    occurredAtEpochMs = nowEpoch,
                )
                preparedEntries.add(PreparedBatchEntry.OneTime(occurrence, reminder, event))
                createdOccurrenceIds.add(occId)
                affectedDates.add(input.dueDateLocal)
                if (reminder != null) reminderOccurrenceIds.add(occId)
            } else {
                // Every recurring task in a batch receives its own independent seriesId & rootSeriesId
                val seriesId = UUID.randomUUID().toString()
                val series = TaskSeries(
                    id = seriesId,
                    rootSeriesId = seriesId,
                    title = trimmedTitle,
                    description = trimmedDesc,
                    priority = input.priority,
                    startTimeLocal = input.startTimeLocal,
                    endTimeLocal = input.endTimeLocal,
                    dueTimeLocal = input.dueTimeLocal,
                    reminderLeadTime = effectiveLeadTime,
                    isActive = true,
                    createdAtEpochMs = nowEpoch,
                    updatedAtEpochMs = nowEpoch,
                )
                val effectiveWeekdays = if (input.recurrenceFrequency == RecurrenceFrequency.WEEKLY) {
                    input.selectedWeekdays.ifEmpty { setOf(input.dueDateLocal.dayOfWeek) }
                } else {
                    emptySet()
                }
                val rule = RecurrenceRule(
                    id = UUID.randomUUID().toString(),
                    seriesId = seriesId,
                    frequency = input.recurrenceFrequency,
                    interval = input.recurrenceInterval.coerceAtLeast(1),
                    selectedWeekdays = effectiveWeekdays,
                    dayOfMonth = if (input.recurrenceFrequency == RecurrenceFrequency.MONTHLY && !input.isLastDayOfMonth) {
                        (input.dayOfMonth ?: input.dueDateLocal.dayOfMonth).coerceIn(1, 31)
                    } else {
                        null
                    },
                    isLastDayOfMonth = input.recurrenceFrequency == RecurrenceFrequency.MONTHLY && input.isLastDayOfMonth,
                    startDateLocal = input.dueDateLocal,
                    endDateLocal = null,
                    isEnabled = true,
                    generatedThroughDateLocal = if (!input.dueDateLocal.isAfter(horizonEnd)) horizonEnd else null,
                    updatedAtEpochMs = nowEpoch,
                )
                val horizonCandidates = recurrenceEngine.generateCandidateDates(
                    rule = rule,
                    windowStart = localToday,
                    windowEnd = horizonEnd,
                )
                val candidateDates = horizonCandidates.ifEmpty {
                    listOfNotNull(recurrenceEngine.findFirstCandidateOnOrAfter(rule, localToday))
                }
                if (candidateDates.isEmpty()) {
                    return CreateTasksBatchResult.ValidationError(
                        itemErrors = mapOf(inputs.indexOf(input) to "Recurrence produces no valid dates."),
                        message = "Task \"$trimmedTitle\" has a recurrence rule with no valid upcoming dates.",
                    )
                }

                val occurrences = ArrayList<TaskOccurrence>(candidateDates.size)
                val reminders = ArrayList<Reminder>(candidateDates.size)
                val events = ArrayList<TaskEvent>(candidateDates.size)
                candidateDates.forEach { slotDate ->
                    val occId = UUID.randomUUID().toString()
                    occurrences.add(
                        TaskOccurrence(
                            id = occId,
                            seriesId = seriesId,
                            rootSeriesId = seriesId,
                            occurrenceDateLocal = slotDate,
                            title = trimmedTitle,
                            description = trimmedDesc,
                            priority = input.priority,
                            dueDateLocal = slotDate,
                            startTimeLocal = input.startTimeLocal,
                            endTimeLocal = input.endTimeLocal,
                            dueTimeLocal = input.dueTimeLocal,
                            status = OccurrenceStatus.PENDING,
                            createdAtEpochMs = nowEpoch,
                            updatedAtEpochMs = nowEpoch,
                        )
                    )
                    buildUnscheduledReminderIfNeeded(occId, effectiveLeadTime, nowEpoch)?.let { reminders.add(it) }
                    events.add(
                        TaskEvent(
                            id = UUID.randomUUID().toString(),
                            occurrenceId = occId,
                            seriesId = seriesId,
                            eventType = TaskEventType.CREATED,
                            previousStateJson = null,
                            newStateJson = OccurrenceStatus.PENDING.name,
                            localDateKey = localToday,
                            occurredAtEpochMs = nowEpoch,
                        )
                    )
                    affectedDates.add(slotDate)
                }

                preparedEntries.add(
                    PreparedBatchEntry.Recurring(series, rule, occurrences, reminders, events)
                )
                createdOccurrenceIds.add(occurrences.first().id)
                createdSeriesIds.add(seriesId)
                if (reminders.isNotEmpty()) reminderSeriesIds.add(seriesId)
            }
        }

        // Single atomic Room transaction: either EVERY task persists or NONE do.
        try {
            taskRepository.runInTransaction {
                for (entry in preparedEntries) {
                    when (entry) {
                        is PreparedBatchEntry.OneTime -> {
                            taskRepository.createOneTimeTask(
                                occurrence = entry.occurrence,
                                reminder = entry.reminder,
                                initialEvent = entry.createdEvent,
                            )
                        }

                        is PreparedBatchEntry.Recurring -> {
                            taskRepository.createRecurringSeries(
                                series = entry.series,
                                rule = entry.rule,
                                initialOccurrences = entry.occurrences,
                                reminders = entry.reminders,
                                initialEvents = entry.createdEvents,
                            )
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return CreateTasksBatchResult.TransactionFailure(
                message = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not save tasks. No tasks were created.",
            )
        }

        // Post-commit reminder reconciliation (outside Room transaction).
        // Failures never roll back committed tasks, and counts reflect actual state honestly.
        var scheduledReminders = 0
        var failedReminders = 0

        for (occId in reminderOccurrenceIds) {
            val outcome = try {
                reconcileRemindersUseCase.syncOccurrenceReminder(occId)
                val state = taskRepository.getOccurrenceDetails(occId)?.reminder?.scheduleState
                if (state == ReminderScheduleState.SCHEDULED ||
                    state == ReminderScheduleState.INEXACT_FALLBACK
                ) {
                    true
                } else {
                    false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                false
            }
            if (outcome) scheduledReminders++ else failedReminders++
        }

        for (seriesId in reminderSeriesIds) {
            val outcome = try {
                reconcileRemindersUseCase.syncSeriesReminders(seriesId)
                val firstOcc = preparedEntries
                    .filterIsInstance<PreparedBatchEntry.Recurring>()
                    .firstOrNull { it.series.id == seriesId }
                    ?.occurrences
                    ?.firstOrNull()
                val state = firstOcc?.let { taskRepository.getOccurrenceDetails(it.id)?.reminder?.scheduleState }
                if (state == ReminderScheduleState.SCHEDULED ||
                    state == ReminderScheduleState.INEXACT_FALLBACK
                ) {
                    true
                } else {
                    false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                false
            }
            if (outcome) scheduledReminders++ else failedReminders++
        }

        // Post-commit analytics snapshot refresh (best-effort; never alters committed tasks)
        try {
            if (affectedDates.isNotEmpty()) {
                reconcileStrictTrackingUseCase.refreshSnapshotsForDates(affectedDates)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Snapshot remains rebuildable from TaskEvent/TaskOccurrence history
        }

        return CreateTasksBatchResult.Success(
            createdCount = inputs.size,
            createdOccurrenceIds = createdOccurrenceIds,
            createdSeriesIds = createdSeriesIds,
            scheduledReminderCount = scheduledReminders,
            failedReminderCount = failedReminders,
        )
    }

    private fun validateEntry(input: CreateTaskInput): String? {
        if (input.title.trim().isEmpty()) {
            return "Title is required."
        }
        if (input.startTimeLocal != null && input.endTimeLocal != null &&
            input.endTimeLocal.isBefore(input.startTimeLocal)
        ) {
            return "End time cannot be before start time."
        }
        if (input.recurrenceInterval < 1) {
            return "Recurrence interval must be at least 1."
        }
        if (input.recurrenceFrequency == RecurrenceFrequency.MONTHLY &&
            !input.isLastDayOfMonth &&
            input.dayOfMonth != null &&
            input.dayOfMonth !in 1..31
        ) {
            return "Day of month must be between 1 and 31."
        }
        return null
    }

    private fun buildUnscheduledReminderIfNeeded(
        occurrenceId: String,
        leadTime: ReminderLeadTime,
        nowEpoch: Long,
    ): Reminder? {
        if (leadTime == ReminderLeadTime.NONE) return null
        return Reminder(
            id = UUID.randomUUID().toString(),
            occurrenceId = occurrenceId,
            leadTimeType = leadTime,
            isEnabled = true,
            scheduledTriggerEpochMs = null,
            alarmRequestCode = AlarmRequestCode.forOccurrence(occurrenceId),
            scheduleState = ReminderScheduleState.UNSCHEDULED,
            updatedAtEpochMs = nowEpoch,
        )
    }

    companion object {
        const val MAX_BATCH_SIZE = 50
    }
}
