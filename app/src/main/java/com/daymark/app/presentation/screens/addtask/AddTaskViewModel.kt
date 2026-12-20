package com.daymark.app.presentation.screens.addtask

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.notification.HapticController
import com.daymark.app.domain.notification.HapticSignal
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.usecase.CreateTaskInput
import com.daymark.app.domain.usecase.CreateTaskResult
import com.daymark.app.domain.usecase.CreateTaskUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject

enum class AddTaskStage(val index: Int, val shortTitle: String, val heading: String) {
    DETAILS(0, "Details", "Title & Description"),
    PRIORITY(1, "Priority", "Eisenhower Priority"),
    SCHEDULE(2, "Schedule", "Date, Time & Recurrence"),
    REMINDER(3, "Reminder", "Local Reminder & Save"),
}

data class AddTaskUiState(
    val currentStage: AddTaskStage = AddTaskStage.DETAILS,
    val title: String = "",
    val description: String = "",
    val titleError: String? = null,
    val priority: EisenhowerPriority = EisenhowerPriority.IMPORTANT_URGENT,
    val dueDate: LocalDate = LocalDate.of(2026, 12, 10),
    val startTime: LocalTime? = null,
    val endTime: LocalTime? = null,
    val dueTime: LocalTime? = null,
    val repeatEnabled: Boolean = false,
    val recurrenceFrequency: RecurrenceFrequency = RecurrenceFrequency.NONE,
    val selectedWeekdays: Set<DayOfWeek> = setOf(DayOfWeek.THURSDAY),
    val dayOfMonth: Int = 10,
    val isLastDayOfMonth: Boolean = false,
    val reminderEnabled: Boolean = true,
    val reminderLeadTime: ReminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
    val isSaving: Boolean = false,
    val savedEventToken: Long = 0L,
)

@HiltViewModel
class AddTaskViewModel @Inject constructor(
    private val createTaskUseCase: CreateTaskUseCase,
    private val preferencesRepository: PreferencesRepository,
    private val hapticController: HapticController,
    private val timeProvider: DaymarkTimeProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<AddTaskUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val prefs = preferencesRepository.observePreferences().first()
            _uiState.update { state ->
                if (state.title.isEmpty()) {
                    state.copy(
                        reminderEnabled = prefs.notificationsEnabled && prefs.defaultLeadTime != ReminderLeadTime.NONE,
                        reminderLeadTime = prefs.defaultLeadTime,
                    )
                } else {
                    state
                }
            }
        }
    }

    private fun initialState(): AddTaskUiState {
        val today = timeProvider.todayLocal()
        return AddTaskUiState(
            dueDate = today,
            selectedWeekdays = setOf(today.dayOfWeek),
            dayOfMonth = today.dayOfMonth,
        )
    }

    fun setStage(stage: AddTaskStage) {
        _uiState.update { it.copy(currentStage = stage) }
    }

    fun goToNextStage() {
        val current = _uiState.value
        if (current.currentStage == AddTaskStage.DETAILS && current.title.isBlank()) {
            _uiState.update { it.copy(titleError = "Task title is required") }
            return
        }
        val nextIndex = (current.currentStage.index + 1).coerceAtMost(AddTaskStage.entries.lastIndex)
        _uiState.update {
            it.copy(
                currentStage = AddTaskStage.entries[nextIndex],
                titleError = null,
            )
        }
    }

    fun goToPreviousStage() {
        val prevIndex = (_uiState.value.currentStage.index - 1).coerceAtLeast(0)
        _uiState.update { it.copy(currentStage = AddTaskStage.entries[prevIndex]) }
    }

    fun updateTitle(value: String) {
        _uiState.update {
            it.copy(
                title = value,
                titleError = if (value.isNotBlank()) null else it.titleError,
            )
        }
    }

    fun updateDescription(value: String) {
        _uiState.update { it.copy(description = value) }
    }

    fun selectPriority(priority: EisenhowerPriority) {
        _uiState.update { it.copy(priority = priority) }
    }

    fun updateDueDate(date: LocalDate) {
        _uiState.update {
            it.copy(
                dueDate = date,
                dayOfMonth = date.dayOfMonth,
            )
        }
    }

    fun updateStartTime(time: LocalTime?) {
        _uiState.update { it.copy(startTime = time) }
    }

    fun updateEndTime(time: LocalTime?) {
        _uiState.update { it.copy(endTime = time) }
    }

    fun updateDueTime(time: LocalTime?) {
        _uiState.update { it.copy(dueTime = time) }
    }

    fun setRepeatEnabled(enabled: Boolean) {
        _uiState.update { state ->
            val freq = if (!enabled) {
                RecurrenceFrequency.NONE
            } else if (state.recurrenceFrequency == RecurrenceFrequency.NONE) {
                RecurrenceFrequency.WEEKLY
            } else {
                state.recurrenceFrequency
            }
            state.copy(repeatEnabled = enabled, recurrenceFrequency = freq)
        }
    }

    fun selectRecurrenceFrequency(frequency: RecurrenceFrequency) {
        _uiState.update {
            it.copy(
                recurrenceFrequency = frequency,
                repeatEnabled = frequency != RecurrenceFrequency.NONE,
            )
        }
    }

    fun toggleWeekday(dayOfWeek: DayOfWeek) {
        _uiState.update { state ->
            val updated = if (dayOfWeek in state.selectedWeekdays) {
                if (state.selectedWeekdays.size > 1) {
                    state.selectedWeekdays - dayOfWeek
                } else {
                    state.selectedWeekdays
                }
            } else {
                state.selectedWeekdays + dayOfWeek
            }
            state.copy(selectedWeekdays = updated)
        }
    }

    fun selectDayOfMonth(day: Int) {
        _uiState.update { it.copy(dayOfMonth = day.coerceIn(1, 31), isLastDayOfMonth = false) }
    }

    fun setLastDayOfMonth(enabled: Boolean) {
        _uiState.update { it.copy(isLastDayOfMonth = enabled) }
    }

    fun setReminderEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(
                reminderEnabled = enabled,
                reminderLeadTime = if (enabled && it.reminderLeadTime == ReminderLeadTime.NONE) {
                    ReminderLeadTime.FIFTEEN_MINUTES
                } else if (!enabled) {
                    ReminderLeadTime.NONE
                } else {
                    it.reminderLeadTime
                },
            )
        }
    }

    fun selectReminderLeadTime(leadTime: ReminderLeadTime) {
        _uiState.update {
            it.copy(
                reminderLeadTime = leadTime,
                reminderEnabled = leadTime != ReminderLeadTime.NONE,
            )
        }
    }

    fun saveTask() {
        val current = _uiState.value
        if (current.isSaving) return
        if (current.title.isBlank()) {
            _uiState.update {
                it.copy(
                    currentStage = AddTaskStage.DETAILS,
                    titleError = "Task title is required",
                )
            }
            return
        }

        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val result = createTaskUseCase(
                CreateTaskInput(
                    title = current.title,
                    description = current.description,
                    priority = current.priority,
                    dueDateLocal = current.dueDate,
                    startTimeLocal = current.startTime,
                    endTimeLocal = current.endTime,
                    dueTimeLocal = current.dueTime,
                    recurrenceFrequency = if (current.repeatEnabled) current.recurrenceFrequency else RecurrenceFrequency.NONE,
                    selectedWeekdays = current.selectedWeekdays,
                    dayOfMonth = current.dayOfMonth,
                    isLastDayOfMonth = current.isLastDayOfMonth,
                    reminderLeadTime = current.reminderLeadTime,
                    reminderEnabled = current.reminderEnabled,
                ),
            )
            when (result) {
                is CreateTaskResult.Success -> {
                    hapticController.perform(HapticSignal.TASK_SAVED)
                    val token = _uiState.value.savedEventToken + 1L
                    _uiState.value = initialState().copy(savedEventToken = token)
                }
                is CreateTaskResult.ValidationError -> {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            currentStage = AddTaskStage.DETAILS,
                            titleError = result.message,
                        )
                    }
                }
            }
        }
    }

    fun resetForm() {
        val currentToken = _uiState.value.savedEventToken
        _uiState.value = initialState().copy(savedEventToken = currentToken)
    }
}
