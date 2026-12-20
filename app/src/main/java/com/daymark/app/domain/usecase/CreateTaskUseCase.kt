package com.daymark.app.domain.usecase

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.model.EisenhowerPriority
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
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import javax.inject.Inject

data class CreateTaskInput(
    val title: String,
    val description: String = "",
    val priority: EisenhowerPriority,
    val dueDateLocal: LocalDate,
    val startTimeLocal: LocalTime? = null,
    val endTimeLocal: LocalTime? = null,
    val dueTimeLocal: LocalTime? = null,
    val recurrenceFrequency: RecurrenceFrequency = RecurrenceFrequency.NONE,
    val recurrenceInterval: Int = 1,
    val selectedWeekdays: Set<DayOfWeek> = emptySet(),
    val dayOfMonth: Int? = null,
    val isLastDayOfMonth: Boolean = false,
    val reminderLeadTime: ReminderLeadTime = ReminderLeadTime.NONE,
    val reminderEnabled: Boolean = false,
)

sealed interface CreateTaskResult {
    data class Success(val occurrenceId: String, val seriesId: String?) : CreateTaskResult
    data class ValidationError(val message: String) : CreateTaskResult
}

class CreateTaskUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val recurrenceEngine: RecurrenceEngine,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
) {
    suspend operator fun invoke(input: CreateTaskInput): CreateTaskResult {
        val trimmedTitle = input.title.trim()
        if (trimmedTitle.isEmpty()) {
            return CreateTaskResult.ValidationError("Task title is required")
        }

        val nowEpoch = timeProvider.nowInstantEpochMs()
        val nowZoned = timeProvider.nowZoned()
        val localToday = nowZoned.toLocalDate()
        val isRecurring = input.recurrenceFrequency != RecurrenceFrequency.NONE
        val effectiveLeadTime = if (input.reminderEnabled) input.reminderLeadTime else ReminderLeadTime.NONE

        if (!isRecurring) {
            val occurrenceId = UUID.randomUUID().toString()
            val reminder = buildUnscheduledReminderIfNeeded(occurrenceId, effectiveLeadTime, nowEpoch)
            val occurrence = TaskOccurrence(
                id = occurrenceId,
                seriesId = null,
                occurrenceDateLocal = null,
                title = trimmedTitle,
                description = input.description.trim(),
                priority = input.priority,
                dueDateLocal = input.dueDateLocal,
                startTimeLocal = input.startTimeLocal,
                endTimeLocal = input.endTimeLocal,
                dueTimeLocal = input.dueTimeLocal,
                status = OccurrenceStatus.PENDING,
                createdAtEpochMs = nowEpoch,
                updatedAtEpochMs = nowEpoch,
            )
            val createdEvent = TaskEvent(
                id = UUID.randomUUID().toString(),
                occurrenceId = occurrenceId,
                seriesId = null,
                eventType = TaskEventType.CREATED,
                previousStateJson = null,
                newStateJson = OccurrenceStatus.PENDING.name,
                localDateKey = localToday,
                occurredAtEpochMs = nowEpoch,
            )
            taskRepository.createOneTimeTask(
                occurrence = occurrence,
                reminder = reminder,
                initialEvent = createdEvent,
            )
            if (reminder != null) {
                reconcileRemindersUseCase.syncOccurrenceReminder(occurrenceId)
            }
            reconcileStrictTrackingUseCase.refreshSnapshotsForDates(setOf(input.dueDateLocal))
            return CreateTaskResult.Success(occurrenceId = occurrenceId, seriesId = null)
        }

        val seriesId = UUID.randomUUID().toString()
        val series = TaskSeries(
            id = seriesId,
            rootSeriesId = seriesId,
            title = trimmedTitle,
            description = input.description.trim(),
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
        val horizonEnd = recurrenceEngine.horizonEnd(localToday)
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
        // If the first valid scheduled date falls beyond the 14-day horizon (e.g., Monthly day 31
        // created early in the month), materialize that single next occurrence so the series is visible.
        val candidateDates = horizonCandidates.ifEmpty {
            listOfNotNull(recurrenceEngine.findFirstCandidateOnOrAfter(rule, localToday))
        }

        val occurrences = mutableListOf<TaskOccurrence>()
        val reminders = mutableListOf<Reminder>()
        val events = mutableListOf<TaskEvent>()

        candidateDates.forEach { slotDate ->
            val occId = UUID.randomUUID().toString()
            occurrences.add(
                TaskOccurrence(
                    id = occId,
                    seriesId = seriesId,
                    rootSeriesId = seriesId,
                    occurrenceDateLocal = slotDate,
                    title = trimmedTitle,
                    description = input.description.trim(),
                    priority = input.priority,
                    dueDateLocal = slotDate,
                    startTimeLocal = input.startTimeLocal,
                    endTimeLocal = input.endTimeLocal,
                    dueTimeLocal = input.dueTimeLocal,
                    status = OccurrenceStatus.PENDING,
                    createdAtEpochMs = nowEpoch,
                    updatedAtEpochMs = nowEpoch,
                ),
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
                ),
            )
        }

        taskRepository.createRecurringSeries(
            series = series,
            rule = rule,
            initialOccurrences = occurrences,
            reminders = reminders,
            initialEvents = events,
        )
        if (reminders.isNotEmpty()) {
            reconcileRemindersUseCase.syncSeriesReminders(seriesId)
        }
        reconcileStrictTrackingUseCase.refreshSnapshotsForDates(occurrences.map { it.dueDateLocal }.toSet())
        return CreateTaskResult.Success(
            occurrenceId = occurrences.firstOrNull()?.id.orEmpty(),
            seriesId = seriesId,
        )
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
}
