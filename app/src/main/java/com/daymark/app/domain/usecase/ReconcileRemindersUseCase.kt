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
import com.daymark.app.domain.notification.NotificationPostResult
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.notification.TaskNotificationPresenter
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.repository.ReminderRepository
import com.daymark.app.domain.repository.ReminderRetryMetadata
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
    private val inFlightGuardKeys = mutableSetOf<String>()
    private val recentPostedGuardKeys = LinkedHashSet<String>()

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
            val freshDetails = taskRepository.getOccurrenceDetails(item.occurrence.id) ?: continue
            val freshReminder = freshDetails.reminder ?: continue
            reconcileSingle(freshDetails.occurrence, freshReminder, prefs)
        }
    }

    suspend fun drainPendingObsoleteAlarmCancels() = reconcileMutex.withLock {
        drainPendingObsoleteAlarmCancelsLocked()
    }

    suspend fun reconcileAllReminders() = reconcileMutex.withLock {
        drainPendingObsoleteAlarmCancelsLocked()

        val prefs = preferencesRepository.observePreferences().first()
        val items = reminderRepository.getAllRemindersWithOccurrences()
        preferencesRepository.retainReminderRetryMetadataForIds(items.mapTo(mutableSetOf()) { it.occurrence.id })
        for (item in items) {
            val freshDetails = taskRepository.getOccurrenceDetails(item.occurrence.id) ?: continue
            val freshReminder = freshDetails.reminder ?: continue
            reconcileSingle(freshDetails.occurrence, freshReminder, prefs)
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
        platformScheduler.cancelOccurrenceRetryAlarm(occurrenceId)
        notificationPresenter.dismissTaskReminderNotification(occurrenceId, alarmRequestCode)
        clearGuardForOccurrence(occurrenceId)
        preferencesRepository.clearReminderRetryMetadata(occurrenceId)
    }

    suspend fun handleReminderRetryAlarmFired(occurrenceId: String) = reconcileMutex.withLock {
        val details = taskRepository.getOccurrenceDetails(occurrenceId) ?: return@withLock
        val reminder = details.reminder ?: return@withLock
        val prefs = preferencesRepository.observePreferences().first()
        reconcileSingle(details.occurrence, reminder, prefs)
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
        if (!permissions.hasPostNotificationsPermission ||
            !permissions.appNotificationsEnabled ||
            permissions.reminderChannelImportance == 0
        ) {
            reminderRepository.updateReminderState(
                occurrenceId = occurrence.id,
                state = ReminderScheduleState.PERMISSION_BLOCKED,
                scheduledTriggerEpochMs = reminder.scheduledTriggerEpochMs,
                updatedAtEpochMs = nowEpoch,
            )
            return@withLock
        }

        val guardKey = postGuardKey(occurrence.id, reminder.scheduledTriggerEpochMs)
        if (isGuarded(guardKey) ||
            notificationPresenter.isTaskReminderNotificationActive(occurrence.id, reminder.alarmRequestCode)
        ) {
            recordPostedGuard(guardKey, keepInFlight = false)
            platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
            reminderRepository.updateReminderState(
                occurrenceId = occurrence.id,
                state = ReminderScheduleState.FIRED,
                scheduledTriggerEpochMs = reminder.scheduledTriggerEpochMs,
                updatedAtEpochMs = nowEpoch,
            )
            preferencesRepository.clearReminderRetryMetadata(occurrence.id)
            return@withLock
        }

        inFlightGuardKeys.add(guardKey)
        val postResult = try {
            notificationPresenter.showTaskReminderNotification(
                occurrence = occurrence,
                alarmRequestCode = reminder.alarmRequestCode,
                soundAndVibration = prefs.soundAndVibrationEnabled,
                showQuickComplete = prefs.quickCompleteActionEnabled,
            )
        } catch (t: Throwable) {
            inFlightGuardKeys.remove(guardKey)
            throw t
        }
        if (postResult.isPosted) {
            recordPostedGuard(guardKey, keepInFlight = true)
        } else {
            inFlightGuardKeys.remove(guardKey)
        }

        // Post-check against DB in case an overlapping DB write completed/archived/deleted this row
        val recheck = taskRepository.getOccurrenceDetails(occurrenceId)
        if (recheck == null ||
            recheck.occurrence.isArchived ||
            recheck.occurrence.status != OccurrenceStatus.PENDING ||
            recheck.reminder?.isEnabled != true
        ) {
            inFlightGuardKeys.remove(guardKey)
            notificationPresenter.dismissTaskReminderNotification(occurrenceId, reminder.alarmRequestCode)
            platformScheduler.cancelOccurrenceRetryAlarm(occurrenceId)
            preferencesRepository.clearReminderRetryMetadata(occurrenceId)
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

        val newState = when (postResult) {
            NotificationPostResult.Posted -> {
                platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                preferencesRepository.clearReminderRetryMetadata(occurrence.id)
                ReminderScheduleState.FIRED
            }
            NotificationPostResult.BlockedRuntimePermission,
            NotificationPostResult.BlockedAppNotificationsDisabled,
            is NotificationPostResult.BlockedChannelDisabled,
            -> {
                platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                ReminderScheduleState.PERMISSION_BLOCKED
            }
            is NotificationPostResult.BlockedChannelConfiguration,
            is NotificationPostResult.SecurityOrPlatformFailure,
            -> {
                preferencesRepository.upsertReminderRetryMetadata(
                    ReminderRetryMetadata(
                        occurrenceId = occurrence.id,
                        retryCount = 0,
                        lastAttemptEpochMs = nowEpoch,
                    ),
                )
                platformScheduler.scheduleOccurrenceRetryAlarm(
                    occurrenceId = occurrence.id,
                    triggerAtEpochMs = nowEpoch + RETRY_BACKOFF_MS.first(),
                )
                ReminderScheduleState.POST_FAILED
            }
        }
        try {
            reminderRepository.updateReminderState(
                occurrenceId = occurrence.id,
                state = newState,
                scheduledTriggerEpochMs = reminder.scheduledTriggerEpochMs,
                updatedAtEpochMs = nowEpoch,
            )
        } finally {
            inFlightGuardKeys.remove(guardKey)
        }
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
            platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
            notificationPresenter.dismissTaskReminderNotification(occurrence.id, reminder.alarmRequestCode)
            clearGuardForOccurrence(occurrence.id)
            preferencesRepository.clearReminderRetryMetadata(occurrence.id)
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
            platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
            notificationPresenter.dismissTaskReminderNotification(occurrence.id, reminder.alarmRequestCode)
            clearGuardForOccurrence(occurrence.id)
            preferencesRepository.clearReminderRetryMetadata(occurrence.id)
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
            val isUndeliveredRetryable = reminder.scheduleState == ReminderScheduleState.PERMISSION_BLOCKED ||
                reminder.scheduleState == ReminderScheduleState.POST_FAILED
            if (isUndeliveredRetryable &&
                reminder.scheduledTriggerEpochMs != null &&
                reminder.scheduledTriggerEpochMs <= nowEpoch
            ) {
                val guardKey = postGuardKey(occurrence.id, reminder.scheduledTriggerEpochMs)
                if (isGuarded(guardKey) ||
                    notificationPresenter.isTaskReminderNotificationActive(occurrence.id, reminder.alarmRequestCode)
                ) {
                    recordPostedGuard(guardKey, keepInFlight = false)
                    platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                    preferencesRepository.clearReminderRetryMetadata(occurrence.id)
                    reminderRepository.updateReminderState(
                        occurrenceId = occurrence.id,
                        state = ReminderScheduleState.FIRED,
                        scheduledTriggerEpochMs = reminder.scheduledTriggerEpochMs,
                        updatedAtEpochMs = nowEpoch,
                    )
                    return
                }

                val permissions = platformScheduler.getPermissionStatusSnapshot(prefs.notificationsEnabled)
                val canAttemptPost = permissions.hasPostNotificationsPermission &&
                    permissions.appNotificationsEnabled &&
                    permissions.reminderChannelExists &&
                    permissions.reminderChannelImportance != 0
                if (!canAttemptPost) {
                    platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                    if (reminder.scheduleState != ReminderScheduleState.PERMISSION_BLOCKED) {
                        reminderRepository.updateReminderState(
                            occurrenceId = occurrence.id,
                            state = ReminderScheduleState.PERMISSION_BLOCKED,
                            scheduledTriggerEpochMs = reminder.scheduledTriggerEpochMs,
                            updatedAtEpochMs = nowEpoch,
                        )
                    }
                    return
                }

                val retryMeta = if (reminder.scheduleState == ReminderScheduleState.POST_FAILED) {
                    preferencesRepository.getReminderRetryMetadata()[occurrence.id]
                } else {
                    null
                }
                if (retryMeta != null) {
                    if (retryMeta.retryCount >= MAX_AUTOMATIC_RETRIES) {
                        platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                        return
                    }
                    val backoffMs = RETRY_BACKOFF_MS.getOrElse(retryMeta.retryCount) {
                        RETRY_BACKOFF_MS.last()
                    }
                    val nextEligibleAt = retryMeta.lastAttemptEpochMs + backoffMs
                    if (nowEpoch < nextEligibleAt) {
                        platformScheduler.scheduleOccurrenceRetryAlarm(occurrence.id, nextEligibleAt)
                        return
                    }
                }

                inFlightGuardKeys.add(guardKey)
                val retryResult = try {
                    notificationPresenter.showTaskReminderNotification(
                        occurrence = occurrence,
                        alarmRequestCode = reminder.alarmRequestCode,
                        soundAndVibration = prefs.soundAndVibrationEnabled,
                        showQuickComplete = prefs.quickCompleteActionEnabled,
                    )
                } catch (t: Throwable) {
                    inFlightGuardKeys.remove(guardKey)
                    throw t
                }
                if (retryResult.isPosted) {
                    recordPostedGuard(guardKey, keepInFlight = true)
                } else {
                    inFlightGuardKeys.remove(guardKey)
                }

                // Re-read current Room state before persisting retry result so concurrent
                // edits/completions/reschedules are never overwritten by a stale result.
                val postCheck = taskRepository.getOccurrenceDetails(occurrence.id)
                if (postCheck == null) {
                    inFlightGuardKeys.remove(guardKey)
                    notificationPresenter.dismissTaskReminderNotification(occurrence.id, reminder.alarmRequestCode)
                    platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                    clearGuardForOccurrence(occurrence.id)
                    preferencesRepository.clearReminderRetryMetadata(occurrence.id)
                    return
                }
                if (postCheck.occurrence.isArchived || postCheck.occurrence.status != OccurrenceStatus.PENDING) {
                    inFlightGuardKeys.remove(guardKey)
                    notificationPresenter.dismissTaskReminderNotification(occurrence.id, reminder.alarmRequestCode)
                    platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                    clearGuardForOccurrence(occurrence.id)
                    preferencesRepository.clearReminderRetryMetadata(occurrence.id)
                    reminderRepository.updateReminderState(
                        occurrenceId = occurrence.id,
                        state = ReminderScheduleState.CANCELLED,
                        scheduledTriggerEpochMs = null,
                        updatedAtEpochMs = timeProvider.nowInstantEpochMs(),
                    )
                    return
                }
                val latestRem = postCheck.reminder
                if (latestRem == null || !latestRem.isEnabled || latestRem.leadTimeType == ReminderLeadTime.NONE) {
                    inFlightGuardKeys.remove(guardKey)
                    notificationPresenter.dismissTaskReminderNotification(occurrence.id, reminder.alarmRequestCode)
                    platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                    clearGuardForOccurrence(occurrence.id)
                    preferencesRepository.clearReminderRetryMetadata(occurrence.id)
                    if (latestRem != null) {
                        reminderRepository.updateReminderState(
                            occurrenceId = occurrence.id,
                            state = ReminderScheduleState.UNSCHEDULED,
                            scheduledTriggerEpochMs = null,
                            updatedAtEpochMs = timeProvider.nowInstantEpochMs(),
                        )
                    }
                    return
                }
                if (latestRem.scheduledTriggerEpochMs != reminder.scheduledTriggerEpochMs) {
                    // Rescheduled concurrently; preserve newer configuration.
                    inFlightGuardKeys.remove(guardKey)
                    return
                }

                val retryState = when (retryResult) {
                    NotificationPostResult.Posted -> {
                        platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                        preferencesRepository.clearReminderRetryMetadata(occurrence.id)
                        ReminderScheduleState.FIRED
                    }
                    NotificationPostResult.BlockedRuntimePermission,
                    NotificationPostResult.BlockedAppNotificationsDisabled,
                    is NotificationPostResult.BlockedChannelDisabled,
                    -> {
                        platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                        ReminderScheduleState.PERMISSION_BLOCKED
                    }
                    is NotificationPostResult.BlockedChannelConfiguration,
                    is NotificationPostResult.SecurityOrPlatformFailure,
                    -> {
                        val nextCount = (retryMeta?.retryCount ?: 0) + 1
                        preferencesRepository.upsertReminderRetryMetadata(
                            ReminderRetryMetadata(
                                occurrenceId = occurrence.id,
                                retryCount = nextCount,
                                lastAttemptEpochMs = nowEpoch,
                            ),
                        )
                        if (nextCount < MAX_AUTOMATIC_RETRIES) {
                            val nextBackoff = RETRY_BACKOFF_MS.getOrElse(nextCount) { RETRY_BACKOFF_MS.last() }
                            platformScheduler.scheduleOccurrenceRetryAlarm(occurrence.id, nowEpoch + nextBackoff)
                        } else {
                            platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                        }
                        ReminderScheduleState.POST_FAILED
                    }
                }
                try {
                    reminderRepository.updateReminderState(
                        occurrenceId = occurrence.id,
                        state = retryState,
                        scheduledTriggerEpochMs = reminder.scheduledTriggerEpochMs,
                        updatedAtEpochMs = nowEpoch,
                    )
                } finally {
                    inFlightGuardKeys.remove(guardKey)
                }
                return
            }

            if (reminder.scheduleState == ReminderScheduleState.SCHEDULED ||
                reminder.scheduleState == ReminderScheduleState.INEXACT_FALLBACK ||
                reminder.scheduleState == ReminderScheduleState.PERMISSION_BLOCKED ||
                reminder.scheduleState == ReminderScheduleState.POST_FAILED
            ) {
                platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
                clearGuardForOccurrence(occurrence.id)
                preferencesRepository.clearReminderRetryMetadata(occurrence.id)
                reminderRepository.updateReminderState(
                    occurrenceId = occurrence.id,
                    state = ReminderScheduleState.UNSCHEDULED,
                    scheduledTriggerEpochMs = null,
                    updatedAtEpochMs = nowEpoch,
                )
            }
            return
        }

        platformScheduler.cancelOccurrenceRetryAlarm(occurrence.id)
        clearGuardForOccurrence(occurrence.id)
        preferencesRepository.clearReminderRetryMetadata(occurrence.id)

        val permissionStatus = platformScheduler.getPermissionStatusSnapshot(prefs.notificationsEnabled)
        if (!permissionStatus.hasPostNotificationsPermission ||
            !permissionStatus.appNotificationsEnabled ||
            permissionStatus.reminderChannelImportance == 0
        ) {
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

    private fun isGuarded(guardKey: String): Boolean =
        guardKey in inFlightGuardKeys || guardKey in recentPostedGuardKeys

    private fun recordPostedGuard(guardKey: String, keepInFlight: Boolean) {
        if (keepInFlight) {
            inFlightGuardKeys.add(guardKey)
        }
        recentPostedGuardKeys.remove(guardKey)
        recentPostedGuardKeys.add(guardKey)
        while (recentPostedGuardKeys.size > MAX_IN_PROCESS_GUARD_ENTRIES) {
            val iterator = recentPostedGuardKeys.iterator()
            if (!iterator.hasNext()) break
            val oldest = iterator.next()
            if (oldest in inFlightGuardKeys) break
            iterator.remove()
        }
    }

    private fun postGuardKey(occurrenceId: String, triggerEpochMs: Long?): String =
        "$occurrenceId|${triggerEpochMs ?: -1L}"

    private fun clearGuardForOccurrence(occurrenceId: String) {
        inFlightGuardKeys.removeAll { it.startsWith("$occurrenceId|") }
        recentPostedGuardKeys.removeAll { it.startsWith("$occurrenceId|") }
    }

    internal fun currentGuardSizeForTest(): Int = recentPostedGuardKeys.size

    companion object {
        const val MAX_AUTOMATIC_RETRIES = 3
        const val MAX_IN_PROCESS_GUARD_ENTRIES = 256
        val RETRY_BACKOFF_MS = listOf(60_000L, 300_000L, 900_000L)
    }
}
