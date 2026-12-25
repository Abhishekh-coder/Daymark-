package com.daymark.app.presentation.screens.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.notification.HapticController
import com.daymark.app.domain.notification.HapticSignal
import com.daymark.app.domain.notification.NotificationPostResult
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.notification.TaskNotificationPresenter
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.repository.ReminderRepository
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime
import javax.inject.Inject

data class NotificationSettingsUiState(
    val localNotificationsEnabled: Boolean = true,
    val defaultLeadTime: ReminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
    val dailyOverdueSummaryTimeLocal: LocalTime = LocalTime.of(8, 30),
    val soundAndVibration: Boolean = true,
    val quickCompleteAction: Boolean = true,
    val hasPostNotificationsPermission: Boolean = true,
    val appNotificationsEnabled: Boolean = true,
    val canScheduleExactAlarms: Boolean = true,
    val ignoringBatteryOptimizations: Boolean = true,
    val channelSoundEnabled: Boolean = true,
    val channelImportanceSufficient: Boolean = true,
    val deviceRingerNormal: Boolean = true,
    val dndActive: Boolean = false,
    val scheduledRemindersCount: Int = 0,
    val permissionBlockedRemindersCount: Int = 0,
    val lastTestNotificationResult: NotificationPostResult? = null,
)

@HiltViewModel
class NotificationSettingsViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    reminderRepository: ReminderRepository,
    private val platformScheduler: ReminderPlatformScheduler,
    private val notificationPresenter: TaskNotificationPresenter,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val hapticController: HapticController,
) : ViewModel() {

    private val refreshTick = MutableStateFlow(0L)
    private val testResult = MutableStateFlow<NotificationPostResult?>(null)

    val uiState: StateFlow<NotificationSettingsUiState> = combine(
        preferencesRepository.observePreferences(),
        reminderRepository.observeAllReminders(),
        refreshTick,
        testResult,
    ) { prefs, reminders, _, latestTestResult ->
        val permissions = platformScheduler.getPermissionStatusSnapshot(prefs.notificationsEnabled)
        NotificationSettingsUiState(
            localNotificationsEnabled = prefs.notificationsEnabled,
            defaultLeadTime = prefs.defaultLeadTime,
            dailyOverdueSummaryTimeLocal = prefs.dailyOverdueSummaryTimeLocal,
            soundAndVibration = prefs.soundAndVibrationEnabled,
            quickCompleteAction = prefs.quickCompleteActionEnabled,
            hasPostNotificationsPermission = permissions.hasPostNotificationsPermission,
            appNotificationsEnabled = permissions.appNotificationsEnabled,
            canScheduleExactAlarms = permissions.canScheduleExactAlarms,
            ignoringBatteryOptimizations = permissions.ignoringBatteryOptimizations,
            channelSoundEnabled = permissions.channelSoundEnabled,
            channelImportanceSufficient = permissions.channelImportanceSufficient,
            deviceRingerNormal = permissions.deviceRingerNormal,
            dndActive = permissions.dndActive,
            scheduledRemindersCount = reminders.count {
                it.isEnabled && (
                    it.scheduleState == ReminderScheduleState.SCHEDULED ||
                        it.scheduleState == ReminderScheduleState.INEXACT_FALLBACK
                    )
            },
            permissionBlockedRemindersCount = reminders.count {
                it.isEnabled && it.scheduleState == ReminderScheduleState.PERMISSION_BLOCKED
            },
            lastTestNotificationResult = latestTestResult,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = NotificationSettingsUiState(),
    )

    fun sendTestNotification() {
        viewModelScope.launch {
            hapticController.perform(HapticSignal.SELECTION)
            val result = notificationPresenter.postTestNotification(
                soundAndVibration = uiState.value.soundAndVibration,
            )
            testResult.value = result
            refreshTick.update { it + 1L }
        }
    }

    fun refreshPermissionsAndReconcile() {
        refreshTick.update { it + 1L }
        viewModelScope.launch {
            reconcileRemindersUseCase.reconcileAllReminders()
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            hapticController.perform(HapticSignal.SELECTION)
            preferencesRepository.setNotificationsEnabled(enabled)
            reconcileRemindersUseCase.reconcileAllReminders()
        }
    }

    fun selectDefaultLeadTime(leadTime: ReminderLeadTime) {
        viewModelScope.launch {
            hapticController.perform(HapticSignal.SELECTION)
            preferencesRepository.setDefaultLeadTime(leadTime)
        }
    }

    fun setDailyOverdueSummaryTime(time: LocalTime) {
        viewModelScope.launch {
            hapticController.perform(HapticSignal.SELECTION)
            preferencesRepository.setDailyOverdueSummaryTime(time)
            reconcileRemindersUseCase.reconcileAllReminders()
        }
    }

    fun setSoundAndVibrationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            hapticController.perform(HapticSignal.SELECTION)
            preferencesRepository.setSoundAndVibrationEnabled(enabled)
        }
    }

    fun setQuickCompleteActionEnabled(enabled: Boolean) {
        viewModelScope.launch {
            hapticController.perform(HapticSignal.SELECTION)
            preferencesRepository.setQuickCompleteActionEnabled(enabled)
        }
    }
}
