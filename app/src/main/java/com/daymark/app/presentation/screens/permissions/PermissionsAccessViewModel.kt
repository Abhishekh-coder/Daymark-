package com.daymark.app.presentation.screens.permissions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.domain.notification.HapticController
import com.daymark.app.domain.notification.HapticSignal
import com.daymark.app.domain.notification.NotificationPostResult
import com.daymark.app.domain.notification.PermissionStatusSnapshot
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.notification.TaskNotificationPresenter
import com.daymark.app.domain.repository.PreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PermissionsAccessUiState(
    val snapshot: PermissionStatusSnapshot = PermissionStatusSnapshot(
        notificationsEnabledInPrefs = true,
        hasPostNotificationsPermission = true,
        canScheduleExactAlarms = true,
        ignoringBatteryOptimizations = true,
    ),
    val soundAndVibrationEnabled: Boolean = true,
    val lastTestNotificationResult: NotificationPostResult? = null,
)

@HiltViewModel
class PermissionsAccessViewModel @Inject constructor(
    preferencesRepository: PreferencesRepository,
    private val platformScheduler: ReminderPlatformScheduler,
    private val notificationPresenter: TaskNotificationPresenter,
    private val hapticController: HapticController,
) : ViewModel() {

    private val refreshTick = MutableStateFlow(0L)
    private val testResult = MutableStateFlow<NotificationPostResult?>(null)

    val uiState: StateFlow<PermissionsAccessUiState> = combine(
        preferencesRepository.observePreferences(),
        refreshTick,
        testResult,
    ) { prefs, _, latestTestResult ->
        PermissionsAccessUiState(
            snapshot = platformScheduler.getPermissionStatusSnapshot(prefs.notificationsEnabled),
            soundAndVibrationEnabled = prefs.soundAndVibrationEnabled,
            lastTestNotificationResult = latestTestResult,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PermissionsAccessUiState(),
    )

    fun refresh() {
        refreshTick.update { it + 1L }
    }

    fun sendTestNotification() {
        viewModelScope.launch {
            hapticController.perform(HapticSignal.SELECTION)
            val result = notificationPresenter.postTestNotification(
                soundAndVibration = uiState.value.soundAndVibrationEnabled,
            )
            testResult.value = result
            refreshTick.update { it + 1L }
        }
    }
}
