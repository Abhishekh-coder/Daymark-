package com.daymark.app.core.notification

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.notification.TaskNotificationPresenter
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.repository.TaskRepository
import com.daymark.app.domain.usecase.CompleteTaskUseCase
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

private fun BroadcastReceiver.runAsync(
    dispatchers: AppDispatchers,
    block: suspend () -> Unit,
) {
    val pendingResult: BroadcastReceiver.PendingResult? = goAsync()
    CoroutineScope(SupervisorJob() + dispatchers.io).launch {
        try {
            block()
        } finally {
            pendingResult?.finish()
        }
    }
}

@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {

    @Inject lateinit var reconcileRemindersUseCase: ReconcileRemindersUseCase
    @Inject lateinit var dispatchers: AppDispatchers

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != AndroidReminderPlatformScheduler.ACTION_FIRE_REMINDER &&
            action != AndroidReminderPlatformScheduler.ACTION_RETRY_REMINDER
        ) {
            return
        }
        val occurrenceId = (
            intent.getStringExtra(AndroidReminderPlatformScheduler.EXTRA_OCCURRENCE_ID)
                ?: intent.data?.lastPathSegment
            )?.takeIf { it.isNotBlank() } ?: return

        runAsync(dispatchers) {
            dispatchValidated(action, occurrenceId)
        }
    }

    internal suspend fun handleIntent(intent: Intent): Boolean {
        val action = intent.action ?: return false
        if (action != AndroidReminderPlatformScheduler.ACTION_FIRE_REMINDER &&
            action != AndroidReminderPlatformScheduler.ACTION_RETRY_REMINDER
        ) {
            return false
        }
        val occurrenceId = (
            intent.getStringExtra(AndroidReminderPlatformScheduler.EXTRA_OCCURRENCE_ID)
                ?: intent.data?.lastPathSegment
            )?.takeIf { it.isNotBlank() } ?: return false
        dispatchValidated(action, occurrenceId)
        return true
    }

    private suspend fun dispatchValidated(action: String, occurrenceId: String) {
        if (action == AndroidReminderPlatformScheduler.ACTION_RETRY_REMINDER) {
            reconcileRemindersUseCase.handleReminderRetryAlarmFired(occurrenceId)
        } else {
            reconcileRemindersUseCase.handleReminderAlarmFired(occurrenceId)
        }
    }
}

@AndroidEntryPoint
class QuickCompleteNotificationReceiver : BroadcastReceiver() {

    @Inject lateinit var taskRepository: TaskRepository
    @Inject lateinit var completeTaskUseCase: CompleteTaskUseCase
    @Inject lateinit var notificationPresenter: TaskNotificationPresenter
    @Inject lateinit var dispatchers: AppDispatchers

    override fun onReceive(context: Context, intent: Intent) {
        val occurrenceId = intent.getStringExtra(AndroidReminderPlatformScheduler.EXTRA_OCCURRENCE_ID)
            ?: intent.data?.lastPathSegment
            ?: return

        runAsync(dispatchers) {
            val requestCode = taskRepository.getOccurrenceDetails(occurrenceId)?.reminder?.alarmRequestCode ?: 0
            notificationPresenter.dismissTaskReminderNotification(occurrenceId, requestCode)
            completeTaskUseCase(occurrenceId)
        }
    }
}

@AndroidEntryPoint
class OverdueSummaryReceiver : BroadcastReceiver() {

    @Inject lateinit var taskRepository: TaskRepository
    @Inject lateinit var preferencesRepository: PreferencesRepository
    @Inject lateinit var classificationEngine: TaskClassificationEngine
    @Inject lateinit var notificationPresenter: TaskNotificationPresenter
    @Inject lateinit var reconcileRemindersUseCase: ReconcileRemindersUseCase
    @Inject lateinit var reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase
    @Inject lateinit var timeProvider: DaymarkTimeProvider
    @Inject lateinit var dispatchers: AppDispatchers

    override fun onReceive(context: Context, intent: Intent) {
        runAsync(dispatchers) {
            handleDailySummary()
        }
    }

    internal suspend fun handleDailySummary() {
        reconcileStrictTrackingUseCase()
        val prefs = preferencesRepository.observePreferences().first()
        if (prefs.notificationsEnabled) {
            val active = taskRepository.observeActiveOccurrences().first()
            val classified = classificationEngine.classifyAll(active, timeProvider.nowZoned())
            if (classified.today.isNotEmpty()) {
                val result = notificationPresenter.showDailyOverdueSummaryNotification(
                    overdueCount = classified.today.size,
                    overdueTitles = classified.today.map { it.title },
                    soundAndVibration = prefs.soundAndVibrationEnabled,
                )
                android.util.Log.i("DaymarkNotif", "Daily pending summary post result=$result count=${classified.today.size}")
            }
        }
        reconcileRemindersUseCase.reconcileAllReminders()
    }
}

@AndroidEntryPoint
class BootCompletedReceiver : BroadcastReceiver() {

    @Inject lateinit var reconcileRemindersUseCase: ReconcileRemindersUseCase
    @Inject lateinit var reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase
    @Inject lateinit var dispatchers: AppDispatchers

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            runAsync(dispatchers) {
                reconcileStrictTrackingUseCase()
                reconcileRemindersUseCase.reconcileAllReminders()
            }
        }
    }
}

@AndroidEntryPoint
class TimeChangeReceiver : BroadcastReceiver() {

    @Inject lateinit var reconcileRemindersUseCase: ReconcileRemindersUseCase
    @Inject lateinit var reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase
    @Inject lateinit var dispatchers: AppDispatchers

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_DATE_CHANGED
        ) {
            runAsync(dispatchers) {
                reconcileStrictTrackingUseCase()
                reconcileRemindersUseCase.reconcileAllReminders()
            }
        }
    }
}

@AndroidEntryPoint
class ExactAlarmPermissionChangeReceiver : BroadcastReceiver() {

    @Inject lateinit var reconcileRemindersUseCase: ReconcileRemindersUseCase
    @Inject lateinit var dispatchers: AppDispatchers

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) {
            runAsync(dispatchers) {
                reconcileRemindersUseCase.reconcileAllReminders()
            }
        }
    }
}
