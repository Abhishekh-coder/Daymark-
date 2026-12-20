package com.daymark.app.domain.usecase

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.UserPreferences
import com.daymark.app.domain.notification.AlarmScheduleOutcome
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.notification.TaskNotificationPresenter
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.repository.ReminderRepository
import com.daymark.app.domain.repository.TaskRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reconciles persisted Room [Reminder] state with Android's [ReminderPlatformScheduler]
 * and [TaskNotificationPresenter] across CRUD, lifecycle, reboot, timezone, permission,
 * and alarm-firing events. Serialized via [reconcileMutex] to prevent TOCTOU races and
 * never mutates [com.daymark.app.domain.model.TaskEvent] records.
 */
@Singleton
class ReconcileRemindersUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val reminderRepository: ReminderRepository,
    private val preferencesRepository: PreferencesRepository,
    private val triggerCalculator: ReminderTriggerCalculator,
    private val platformScheduler: ReminderPlatformScheduler,
    private val notificationPresenter: TaskNotificationPresenter,
    private val timeProvider: DaymarkTimeProvider,
) {
    private val reconcileMutex = Mutex()

    suspend fun syncOccurrenceReminder(occurrenceId: String) = reconcileMutex.withLock {
        val details = taskRepository.getOccurrenceDetails(occurrenceId) ?: return@withLock
        val reminder = details.reminder ?: return@withLock
        val prefs = preferencesRepository.observePreferences().first()
        reconcileSingle(details.occurrence, reminder, prefs)
    }

    suspend fun syncSeriesReminders(seriesId: String) = reconcileMutex.withLock {
        val prefs = preferencesRepository.observePreferences().first()
        val seriesItems = reminderRepository.getAllRemindersWithOccurrences()
            .filter { it.occurrence.seriesId == seriesId }
        for (item in seriesItems) {
            reconcileSingle(item.occurrence, item.reminder, prefs)
        }
    }

    suspend fun drainPendingObsoleteAlarmCancels() = reconcileMutex.withLock {
        drainPendingObsoleteAlarmCancelsLocked()
    }

    suspend fun reconcileAllReminders() = reconcileMutex.withLock {
        drainPendingObsoleteAlarmCancelsLocked()

        val prefs = preferencesRepository.observePreferences().first()
        val items = reminderRepository.getAllRemindersWithOccurrences()
        for (item in items) {
            reconcileSingle(item.occurrence, item.reminder, prefs)
        }

        val permissionStatus = platformScheduler.getPermissionStatusSnapshot(prefs.notificationsEnabled)
        if (prefs.notificationsEnabled && permissionStatus.hasPostNotificationsPermission) {
            val nextSummaryEpoch = triggerCalculator.computeNextOverdueSummaryTriggerEpochMs(
                summaryTimeLocal = prefs.dailyOverdueSummaryTimeLocal,
                nowZoned = timeProvider.nowZoned(),
            )
            platformScheduler.scheduleOverdueSummaryAlarm(nextSummaryEpoch)
        } else {
            platformScheduler.cancelOverdueSummaryAlarm()
        }
    }

    private suspend fun drainPendingObsoleteAlarmCancelsLocked() {
        val pending = preferencesRepository.getPendingObsoleteAlarmCancels()
        if (pending.isEmpty()) return
        for (target in pending) {
            platformScheduler.cancelOccurrenceReminder(target.occurrenceId, target.alarmRequestCode)
            notificationPresenter.dismissTaskReminderNotification(target.occurrenceId, target.alarmRequestCode)
        }
        preferencesRepository.removePendingObsoleteAlarmCancels(pending)
    }

    suspend fun cancelDeletedOccurrenceReminder(occurrenceId: String, alarmRequestCode: Int) = reconcileMutex.withLock {
        platformScheduler.cancelOccurrenceReminder(occurrenceId, alarmRequestCode)
        notificationPresenter.dismissTaskReminderNotification(occurrenceId, alarmRequestCode)
    }

    /**
     * Handles an incoming alarm broadcast atomically under [reconcileMutex], verifying
     * occurrence eligibility immediately before and after posting so completed, archived,
     * or concurrently deleted tasks never display stale notifications.
     */
    suspend fun handleReminderAlarmFired(occurrenceId: String) = reconcileMutex.withLock {
        val details = taskRepository.getOccurrenceDetails(occurrenceId) ?: return@withLock
        val reminder = details.reminder ?: return@withLock
        val occurrence = details.occurrence
        val nowEpoch = timeProvider.nowInstantEpochMs()

        if (occurrence.isArchived ||
            occurrence.status != OccurrenceStatus.PENDING ||
            !reminder.isEnabled ||
            reminder.leadTimeType == ReminderLeadTime.NONE
        ) {
            platformScheduler.cancelOccurrenceReminder(occurrence.id, reminder.alarmRequestCode)
            notificationPresenter.dismissTaskReminderNotification(occurrence.id, reminder.alarmRequestCode)
            reminderRepository.updateReminderState(
                occurrenceId = occurrence.id,
                state = ReminderScheduleState.CANCELLED,
                scheduledTriggerEpochMs = null,
                updatedAtEpochMs = nowEpoch,
            )
            return@withLock
        }

        val prefs = preferencesRepository.observePreferences().first()
        if (!prefs.notificationsEnabled) {
            platformScheduler.cancelOccurrenceReminder(occurrence.id, reminder.alarmRequestCode)
            notificationPresenter.dismissTaskReminderNotification(occurrence.id, reminder.alarmRequestCode)
            reminderRepository.updateReminderState(
                occurrenceId = occurrence.id,
                state = ReminderScheduleState.UNSCHEDULED,
                scheduledTriggerEpochMs = null,
                updatedAtEpochMs = nowEpoch,
            )
            return@withLock
        }

        val permissions = platformScheduler.getPermissionStatusSnapshot(prefs.notificationsEnabled)
        if (!permissions.hasPostNotificationsPermission) {
            reminderRepository.updateReminderState(
                occurrenceId = occurrence.id,
                state = ReminderScheduleState.PERMISSION_BLOCKED,
                scheduledTriggerEpochMs = reminder.scheduledTriggerEpochMs,
                updatedAtEpochMs = nowEpoch,
            )
            return@withLock
        }

        val posted = notificationPresenter.showTaskReminderNotification(
            occurrence = occurrence,
            alarmRequestCode = reminder.alarmRequestCode,
            soundAndVibration = prefs.soundAndVibrationEnabled,
            showQuickComplete = prefs.quickCompleteActionEnabled,
        )

        // Post-check against DB in case an overlapping DB write completed/archived/deleted this row
        val recheck = taskRepository.getOccurrenceDetails(occurrenceId)
        if (recheck == null ||
            recheck.occurrence.isArchived ||
            recheck.occurrence.status != OccurrenceStatus.PENDING ||
            recheck.reminder?.isEnabled != true
        ) {
            notificationPresenter.dismissTaskReminderNotification(occurrenceId, reminder.alarmRequestCode)
            if (recheck != null) {
                reminderRepository.updateReminderState(
                    occurrenceId = occurrenceId,
                    state = ReminderScheduleState.CANCELLED,
                    scheduledTriggerEpochMs = null,
                    updatedAtEpochMs = timeProvider.nowInstantEpochMs(),
                )
            }
            return@withLock
        }

        val newState = if (posted) ReminderScheduleState.FIRED else ReminderScheduleState.PERMISSION_BLOCKED
        reminderRepository.updateReminderState(
            occurrenceId = occurrence.id,
            state = newState,
            scheduledTriggerEpochMs = reminder.scheduledTriggerEpochMs,
            updatedAtEpochMs = nowEpoch,
        )
    }

    private suspend fun reconcileSingle(
        occurrence: TaskOccurrence,
        reminder: Reminder,
        prefs: UserPreferences,
    ) {
        val nowZoned = timeProvider.nowZoned()
        val nowEpoch = nowZoned.toInstant().toEpochMilli()

        if (occurrence.isArchived || occurrence.status != OccurrenceStatus.PENDING) {
            platformScheduler.cancelOccurrenceReminder(occurrence.id, reminder.alarmRequestCode)
            notificationPresenter.dismissTaskReminderNotification(occurrence.id, reminder.alarmRequestCode)
            if (reminder.scheduleState != ReminderScheduleState.CANCELLED || reminder.scheduledTriggerEpochMs != null) {
                reminderRepository.updateReminderState(
                    occurrenceId = occurrence.id,
                    state = ReminderScheduleState.CANCELLED,
                    scheduledTriggerEpochMs = null,
                    updatedAtEpochMs = nowEpoch,
                )
            }
            return
        }

        if (!reminder.isEnabled || reminder.leadTimeType == ReminderLeadTime.NONE || !prefs.notificationsEnabled) {
            platformScheduler.cancelOccurrenceReminder(occurrence.id, reminder.alarmRequestCode)
            notificationPresenter.dismissTaskReminderNotification(occurrence.id, reminder.alarmRequestCode)
            if (reminder.scheduleState != ReminderScheduleState.UNSCHEDULED || reminder.scheduledTriggerEpochMs != null) {
                reminderRepository.updateReminderState(
                    occurrenceId = occurrence.id,
                    state = ReminderScheduleState.UNSCHEDULED,
                    scheduledTriggerEpochMs = null,
                    updatedAtEpochMs = nowEpoch,
                )
            }
            return
        }

        val triggerEpochMs = triggerCalculator.computeTriggerEpochMs(
            occurrence = occurrence,
            reminder = reminder,
            nowZoned = nowZoned,
        )

        if (triggerEpochMs == null) {
            platformScheduler.cancelOccurrenceReminder(occurrence.id, reminder.alarmRequestCode)
            if (reminder.scheduleState == ReminderScheduleState.SCHEDULED ||
                reminder.scheduleState == ReminderScheduleState.INEXACT_FALLBACK ||
                reminder.scheduleState == ReminderScheduleState.PERMISSION_BLOCKED
            ) {
                reminderRepository.updateReminderState(
                    occurrenceId = occurrence.id,
                    state = ReminderScheduleState.UNSCHEDULED,
                    scheduledTriggerEpochMs = null,
                    updatedAtEpochMs = nowEpoch,
                )
            }
            return
        }

        val permissionStatus = platformScheduler.getPermissionStatusSnapshot(prefs.notificationsEnabled)
        if (!permissionStatus.hasPostNotificationsPermission) {
            platformScheduler.cancelOccurrenceReminder(occurrence.id, reminder.alarmRequestCode)
            reminderRepository.updateReminderState(
                occurrenceId = occurrence.id,
                state = ReminderScheduleState.PERMISSION_BLOCKED,
                scheduledTriggerEpochMs = triggerEpochMs,
                updatedAtEpochMs = nowEpoch,
            )
            return
        }

        val dispatchResult = platformScheduler.scheduleOccurrenceReminder(
            occurrence = occurrence,
            reminder = reminder,
            triggerAtEpochMs = triggerEpochMs,
        )
        when (dispatchResult.outcome) {
            AlarmScheduleOutcome.EXACT_SCHEDULED -> {
                val persistedTrigger = dispatchResult.scheduledTriggerEpochMs ?: triggerEpochMs
                reminderRepository.updateReminderState(
                    occurrenceId = occurrence.id,
                    state = ReminderScheduleState.SCHEDULED,
                    scheduledTriggerEpochMs = persistedTrigger,
                    updatedAtEpochMs = nowEpoch,
                )
            }
            AlarmScheduleOutcome.INEXACT_FALLBACK_SCHEDULED -> {
                val persistedTrigger = dispatchResult.scheduledTriggerEpochMs ?: triggerEpochMs
                reminderRepository.updateReminderState(
                    occurrenceId = occurrence.id,
                    state = ReminderScheduleState.INEXACT_FALLBACK,
                    scheduledTriggerEpochMs = persistedTrigger,
                    updatedAtEpochMs = nowEpoch,
                )
            }
            AlarmScheduleOutcome.PERMISSION_BLOCKED -> {
                platformScheduler.cancelOccurrenceReminder(occurrence.id, reminder.alarmRequestCode)
                reminderRepository.updateReminderState(
                    occurrenceId = occurrence.id,
                    state = ReminderScheduleState.PERMISSION_BLOCKED,
                    scheduledTriggerEpochMs = triggerEpochMs,
                    updatedAtEpochMs = nowEpoch,
                )
            }
            AlarmScheduleOutcome.EXPIRED_OR_INELIGIBLE -> {
                platformScheduler.cancelOccurrenceReminder(occurrence.id, reminder.alarmRequestCode)
                reminderRepository.updateReminderState(
                    occurrenceId = occurrence.id,
                    state = ReminderScheduleState.UNSCHEDULED,
                    scheduledTriggerEpochMs = null,
                    updatedAtEpochMs = nowEpoch,
                )
            }
        }
    }
}
