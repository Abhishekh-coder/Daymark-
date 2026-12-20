package com.daymark.app.domain.usecase

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.RecurrenceRule
import com.daymark.app.domain.model.RecurringEditScope
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskSeries
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.domain.repository.RecurrenceRepository
import com.daymark.app.domain.repository.ReminderRepository
import com.daymark.app.domain.repository.TaskRepository
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import javax.inject.Inject

data class EditRecurringTaskInput(
    val occurrenceId: String,
    val scope: RecurringEditScope,
    val title: String,
    val description: String,
    val priority: EisenhowerPriority,
    val dueDateLocal: LocalDate,
    val startTimeLocal: LocalTime?,
    val endTimeLocal: LocalTime?,
    val dueTimeLocal: LocalTime?,
    val recurrenceFrequency: RecurrenceFrequency,
    val recurrenceInterval: Int = 1,
    val selectedWeekdays: Set<DayOfWeek>,
    val dayOfMonth: Int?,
    val isLastDayOfMonth: Boolean,
    val reminderEnabled: Boolean,
    val reminderLeadTime: ReminderLeadTime,
)

sealed interface EditRecurringResult {
    data object Success : EditRecurringResult
    data class ValidationError(val message: String) : EditRecurringResult
    data object NotFound : EditRecurringResult
}

class EditRecurringSeriesUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val recurrenceRepository: RecurrenceRepository,
    private val reminderRepository: ReminderRepository,
    private val recurrenceEngine: RecurrenceEngine,
    private val updateTaskUseCase: UpdateTaskUseCase,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
) {

    suspend operator fun invoke(input: EditRecurringTaskInput): EditRecurringResult {
        val trimmedTitle = input.title.trim()
        if (trimmedTitle.isEmpty()) {
            return EditRecurringResult.ValidationError("Task title is required")
        }

        val details = taskRepository.getOccurrenceDetails(input.occurrenceId)
            ?: return EditRecurringResult.NotFound
        val targetOcc = details.occurrence
        val seriesWithRule = details.seriesWithRule

        // If task has no parent series or user picked THIS_OCCURRENCE, update just this occurrence safely
        if (seriesWithRule == null || input.scope == RecurringEditScope.THIS_OCCURRENCE) {
            return when (
                val res = updateTaskUseCase(
                    UpdateTaskInput(
                        occurrenceId = input.occurrenceId,
                        title = trimmedTitle,
                        description = input.description,
                        priority = input.priority,
                        dueDateLocal = input.dueDateLocal,
                        startTimeLocal = input.startTimeLocal,
                        endTimeLocal = input.endTimeLocal,
                        dueTimeLocal = input.dueTimeLocal,
                        reminderEnabled = input.reminderEnabled,
                        reminderLeadTime = input.reminderLeadTime,
                    ),
                )
            ) {
                UpdateTaskResult.Success -> EditRecurringResult.Success
                is UpdateTaskResult.ValidationError -> EditRecurringResult.ValidationError(res.message)
                UpdateTaskResult.NotFound -> EditRecurringResult.NotFound
            }
        }

        val nowEpoch = timeProvider.nowInstantEpochMs()
        val localToday = timeProvider.todayLocal()
        val horizonEnd = recurrenceEngine.horizonEnd(localToday)
        val effectiveLeadTime = if (input.reminderEnabled) input.reminderLeadTime else ReminderLeadTime.NONE

        return when (input.scope) {
            RecurringEditScope.THIS_OCCURRENCE -> EditRecurringResult.Success // handled above
            RecurringEditScope.THIS_AND_FUTURE -> handleThisAndFuture(
                input = input,
                trimmedTitle = trimmedTitle,
                targetOcc = targetOcc,
                oldSeries = seriesWithRule.series,
                oldRule = seriesWithRule.rule,
                effectiveLeadTime = effectiveLeadTime,
                localToday = localToday,
                horizonEnd = horizonEnd,
                nowEpoch = nowEpoch,
            )
            RecurringEditScope.ENTIRE_SERIES -> handleEntireSeries(
                input = input,
                trimmedTitle = trimmedTitle,
                oldSeries = seriesWithRule.series,
                oldRule = seriesWithRule.rule,
                effectiveLeadTime = effectiveLeadTime,
                localToday = localToday,
                horizonEnd = horizonEnd,
                nowEpoch = nowEpoch,
            )
        }
    }

    private suspend fun handleThisAndFuture(
        input: EditRecurringTaskInput,
        trimmedTitle: String,
        targetOcc: TaskOccurrence,
        oldSeries: TaskSeries,
        oldRule: RecurrenceRule,
        effectiveLeadTime: ReminderLeadTime,
        localToday: LocalDate,
        horizonEnd: LocalDate,
        nowEpoch: Long,
    ): EditRecurringResult {
        val splitDate = targetOcc.occurrenceDateLocal ?: targetOcc.dueDateLocal
        val allOldOccurrences = recurrenceRepository.getOccurrencesForSeries(oldSeries.id)
        val idsToDelete = allOldOccurrences
            .filter { occ ->
                val slot = occ.occurrenceDateLocal ?: occ.dueDateLocal
                !slot.isBefore(splitDate) &&
                    occ.status == OccurrenceStatus.PENDING &&
                    !occ.isArchived &&
                    (occ.id == targetOcc.id || !occ.isDetachedFromSeries)
            }
            .map { it.id }

        // If the selected occurrence itself is already COMPLETED_* or MISSED (or archived),
        // preserve it in the old series history and end the old rule on splitDate.
        val targetPreservedOnOldSeries = targetOcc.id !in idsToDelete
        val closedEndDate = if (targetPreservedOnOldSeries) splitDate else splitDate.minusDays(1)
        val closedGeneratedThrough = oldRule.generatedThroughDateLocal?.let {
            if (it.isAfter(closedEndDate)) closedEndDate else it
        }
        val closedOldRule = oldRule.copy(
            endDateLocal = closedEndDate,
            isEnabled = !closedEndDate.isBefore(oldRule.startDateLocal) && oldRule.isEnabled,
            generatedThroughDateLocal = closedGeneratedThrough,
            updatedAtEpochMs = nowEpoch,
        )

        val deletedSlots = allOldOccurrences
            .filter { it.id in idsToDelete }
            .mapNotNull { it.occurrenceDateLocal ?: it.dueDateLocal }
            .toSet()
        val preservedLineageSlots = recurrenceRepository.getExistingSlotsForLineage(oldSeries.rootSeriesId) - deletedSlots

        val newSeriesId = UUID.randomUUID().toString()
        val isRecurringEnabled = input.recurrenceFrequency != RecurrenceFrequency.NONE
        val newStartDate = if (targetPreservedOnOldSeries && input.dueDateLocal == splitDate) {
            splitDate.plusDays(1)
        } else {
            input.dueDateLocal
        }
        val newWeekdays = if (input.recurrenceFrequency == RecurrenceFrequency.WEEKLY) {
            input.selectedWeekdays.ifEmpty { setOf(newStartDate.dayOfWeek) }
        } else {
            emptySet()
        }

        val newSeries = TaskSeries(
            id = newSeriesId,
            rootSeriesId = oldSeries.rootSeriesId,
            title = trimmedTitle,
            description = input.description.trim(),
            priority = input.priority,
            startTimeLocal = input.startTimeLocal,
            endTimeLocal = input.endTimeLocal,
            dueTimeLocal = input.dueTimeLocal,
            reminderLeadTime = effectiveLeadTime,
            isActive = isRecurringEnabled,
            createdAtEpochMs = nowEpoch,
            updatedAtEpochMs = nowEpoch,
        )

        val newRule = RecurrenceRule(
            id = UUID.randomUUID().toString(),
            seriesId = newSeriesId,
            frequency = if (isRecurringEnabled) input.recurrenceFrequency else RecurrenceFrequency.DAILY,
            interval = input.recurrenceInterval.coerceAtLeast(1),
            selectedWeekdays = newWeekdays,
            dayOfMonth = if (input.recurrenceFrequency == RecurrenceFrequency.MONTHLY && !input.isLastDayOfMonth) {
                (input.dayOfMonth ?: input.dueDateLocal.dayOfMonth).coerceIn(1, 31)
            } else {
                null
            },
            isLastDayOfMonth = input.recurrenceFrequency == RecurrenceFrequency.MONTHLY && input.isLastDayOfMonth,
            startDateLocal = newStartDate,
            endDateLocal = oldRule.endDateLocal?.takeIf { !it.isBefore(newStartDate) },
            isEnabled = isRecurringEnabled,
            generatedThroughDateLocal = when {
                !isRecurringEnabled -> newStartDate
                !newStartDate.isAfter(horizonEnd) -> horizonEnd
                else -> null
            },
            updatedAtEpochMs = nowEpoch,
        )

        val candidateDates = if (isRecurringEnabled) {
            val withinHorizon = recurrenceEngine.generateCandidateDates(
                rule = newRule,
                windowStart = newStartDate,
                windowEnd = horizonEnd,
            )
            val seeded = withinHorizon.ifEmpty {
                listOfNotNull(recurrenceEngine.findFirstCandidateOnOrAfter(newRule, newStartDate))
            }
            seeded.filter { it !in preservedLineageSlots }
        } else {
            // User disabled recurrence from this occurrence onward -> emit single detached occurrence
            if (newStartDate !in preservedLineageSlots) listOf(newStartDate) else emptyList()
        }

        val newOccurrences = mutableListOf<TaskOccurrence>()
        val newReminders = mutableListOf<Reminder>()
        val newEvents = mutableListOf<TaskEvent>()

        candidateDates.forEach { slotDate ->
            val occId = UUID.randomUUID().toString()
            newOccurrences.add(
                TaskOccurrence(
                    id = occId,
                    seriesId = if (isRecurringEnabled) newSeriesId else null,
                    rootSeriesId = if (isRecurringEnabled) oldSeries.rootSeriesId else null,
                    occurrenceDateLocal = if (isRecurringEnabled) slotDate else null,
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
            if (effectiveLeadTime != ReminderLeadTime.NONE) {
                newReminders.add(buildUnscheduledReminder(occId, effectiveLeadTime, nowEpoch))
            }
            newEvents.add(
                TaskEvent(
                    id = UUID.randomUUID().toString(),
                    occurrenceId = occId,
                    seriesId = if (isRecurringEnabled) newSeriesId else null,
                    eventType = TaskEventType.CREATED,
                    previousStateJson = null,
                    newStateJson = OccurrenceStatus.PENDING.name,
                    localDateKey = localToday,
                    occurredAtEpochMs = nowEpoch,
                ),
            )
        }

        val existingSeriesReminders = reminderRepository.getRemindersBySeriesId(oldSeries.id)
            .associateBy { it.occurrenceId }

        recurrenceRepository.splitSeriesForThisAndFuture(
            closedOldRule = closedOldRule,
            occurrenceIdsToDelete = idsToDelete,
            newSeries = newSeries,
            newRule = newRule,
            newOccurrences = newOccurrences,
            newReminders = newReminders,
            newEvents = newEvents,
        )
        idsToDelete.forEach { deletedId ->
            existingSeriesReminders[deletedId]?.let { staleRem ->
                reconcileRemindersUseCase.cancelDeletedOccurrenceReminder(deletedId, staleRem.alarmRequestCode)
            }
        }
        if (isRecurringEnabled) {
            reconcileRemindersUseCase.syncSeriesReminders(newSeriesId)
        } else {
            newOccurrences.forEach { reconcileRemindersUseCase.syncOccurrenceReminder(it.id) }
        }
        reconcileStrictTrackingUseCase.refreshSnapshotsForDates(
            (newOccurrences.map { it.dueDateLocal } + localToday).toSet(),
        )
        return EditRecurringResult.Success
    }

    private suspend fun handleEntireSeries(
        input: EditRecurringTaskInput,
        trimmedTitle: String,
        oldSeries: TaskSeries,
        oldRule: RecurrenceRule,
        effectiveLeadTime: ReminderLeadTime,
        localToday: LocalDate,
        horizonEnd: LocalDate,
        nowEpoch: Long,
    ): EditRecurringResult {
        val isRecurringEnabled = input.recurrenceFrequency != RecurrenceFrequency.NONE
        val updatedSeries = oldSeries.copy(
            title = trimmedTitle,
            description = input.description.trim(),
            priority = input.priority,
            startTimeLocal = input.startTimeLocal,
            endTimeLocal = input.endTimeLocal,
            dueTimeLocal = input.dueTimeLocal,
            reminderLeadTime = effectiveLeadTime,
            isActive = isRecurringEnabled,
            updatedAtEpochMs = nowEpoch,
        )
        val newWeekdays = if (input.recurrenceFrequency == RecurrenceFrequency.WEEKLY) {
            input.selectedWeekdays.ifEmpty { setOf(oldRule.startDateLocal.dayOfWeek) }
        } else {
            emptySet()
        }
        val updatedRule = oldRule.copy(
            frequency = if (isRecurringEnabled) input.recurrenceFrequency else oldRule.frequency,
            interval = input.recurrenceInterval.coerceAtLeast(1),
            selectedWeekdays = newWeekdays,
            dayOfMonth = if (input.recurrenceFrequency == RecurrenceFrequency.MONTHLY && !input.isLastDayOfMonth) {
                (input.dayOfMonth ?: oldRule.startDateLocal.dayOfMonth).coerceIn(1, 31)
            } else {
                null
            },
            isLastDayOfMonth = input.recurrenceFrequency == RecurrenceFrequency.MONTHLY && input.isLastDayOfMonth,
            isEnabled = isRecurringEnabled,
            generatedThroughDateLocal = if (isRecurringEnabled) horizonEnd else oldRule.generatedThroughDateLocal,
            updatedAtEpochMs = nowEpoch,
        )

        val existingSeriesReminders = reminderRepository.getRemindersBySeriesId(oldSeries.id)
            .associateBy { it.occurrenceId }
        val allOccurrences = recurrenceRepository.getOccurrencesForSeries(oldSeries.id)
        val occurrencesToUpdate = mutableListOf<TaskOccurrence>()
        val remindersToUpsert = mutableListOf<Reminder>()
        val idsToDelete = mutableListOf<String>()
        val survivingSlots = mutableSetOf<LocalDate>()

        allOccurrences.forEach { occ ->
            val slot = occ.occurrenceDateLocal ?: occ.dueDateLocal
            val isHistoricalOrDetached = occ.status != OccurrenceStatus.PENDING ||
                occ.isArchived ||
                occ.isDetachedFromSeries ||
                slot.isBefore(localToday)

            if (isHistoricalOrDetached) {
                survivingSlots.add(slot)
            } else {
                val stillMatches = isRecurringEnabled && recurrenceEngine.matchesRuleOnDate(updatedRule, slot)
                if (stillMatches) {
                    survivingSlots.add(slot)
                    occurrencesToUpdate.add(
                        occ.copy(
                            title = trimmedTitle,
                            description = input.description.trim(),
                            priority = input.priority,
                            startTimeLocal = input.startTimeLocal,
                            endTimeLocal = input.endTimeLocal,
                            dueTimeLocal = input.dueTimeLocal,
                            updatedAtEpochMs = nowEpoch,
                        ),
                    )
                    val existingRem = existingSeriesReminders[occ.id]
                    if (effectiveLeadTime != ReminderLeadTime.NONE) {
                        remindersToUpsert.add(
                            existingRem?.copy(
                                leadTimeType = effectiveLeadTime,
                                isEnabled = true,
                                scheduledTriggerEpochMs = null,
                                scheduleState = ReminderScheduleState.UNSCHEDULED,
                                updatedAtEpochMs = nowEpoch,
                            ) ?: buildUnscheduledReminder(occ.id, effectiveLeadTime, nowEpoch),
                        )
                    } else if (existingRem != null) {
                        remindersToUpsert.add(
                            existingRem.copy(
                                leadTimeType = ReminderLeadTime.NONE,
                                isEnabled = false,
                                scheduledTriggerEpochMs = null,
                                scheduleState = ReminderScheduleState.UNSCHEDULED,
                                updatedAtEpochMs = nowEpoch,
                            ),
                        )
                    }
                } else {
                    idsToDelete.add(occ.id)
                }
            }
        }

        val existingLineageSlots = recurrenceRepository.getExistingSlotsForLineage(oldSeries.rootSeriesId)
        val currentSeriesSlots = allOccurrences.mapNotNull { it.occurrenceDateLocal ?: it.dueDateLocal }.toSet()
        val blockedLineageSlots = survivingSlots + (existingLineageSlots - currentSeriesSlots)

        val missingDates = if (isRecurringEnabled) {
            val horizonMissing = recurrenceEngine.computeMissingDatesForHorizon(
                series = updatedSeries,
                rule = updatedRule,
                existingSlots = blockedLineageSlots,
                localToday = localToday,
            )
            if (horizonMissing.isEmpty() && survivingSlots.none { !it.isBefore(localToday) }) {
                listOfNotNull(recurrenceEngine.findFirstCandidateOnOrAfter(updatedRule, localToday))
                    .filter { it !in blockedLineageSlots }
            } else {
                horizonMissing
            }
        } else {
            emptyList()
        }

        val newOccurrences = mutableListOf<TaskOccurrence>()
        val newReminders = mutableListOf<Reminder>()
        val newEvents = mutableListOf<TaskEvent>()

        missingDates.forEach { slotDate ->
            val occId = UUID.randomUUID().toString()
            newOccurrences.add(
                TaskOccurrence(
                    id = occId,
                    seriesId = updatedSeries.id,
                    rootSeriesId = updatedSeries.rootSeriesId,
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
            if (effectiveLeadTime != ReminderLeadTime.NONE) {
                newReminders.add(buildUnscheduledReminder(occId, effectiveLeadTime, nowEpoch))
            }
            newEvents.add(
                TaskEvent(
                    id = UUID.randomUUID().toString(),
                    occurrenceId = occId,
                    seriesId = updatedSeries.id,
                    eventType = TaskEventType.CREATED,
                    previousStateJson = null,
                    newStateJson = OccurrenceStatus.PENDING.name,
                    localDateKey = localToday,
                    occurredAtEpochMs = nowEpoch,
                ),
            )
        }

        recurrenceRepository.updateEntireSeriesPreservingHistory(
            updatedSeries = updatedSeries,
            updatedRule = updatedRule,
            occurrencesToUpdate = occurrencesToUpdate,
            remindersToUpsert = remindersToUpsert,
            occurrenceIdsToDelete = idsToDelete,
            newOccurrences = newOccurrences,
            newReminders = newReminders,
            newEvents = newEvents,
        )
        idsToDelete.forEach { deletedId ->
            existingSeriesReminders[deletedId]?.let { staleRem ->
                reconcileRemindersUseCase.cancelDeletedOccurrenceReminder(deletedId, staleRem.alarmRequestCode)
            }
        }
        reconcileRemindersUseCase.syncSeriesReminders(updatedSeries.id)
        reconcileStrictTrackingUseCase.refreshSnapshotsForDates(
            (occurrencesToUpdate.map { it.dueDateLocal } + newOccurrences.map { it.dueDateLocal } + localToday).toSet(),
        )
        return EditRecurringResult.Success
    }

    private fun buildUnscheduledReminder(
        occurrenceId: String,
        leadTime: ReminderLeadTime,
        nowEpoch: Long,
    ): Reminder = Reminder(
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
