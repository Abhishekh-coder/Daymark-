package com.daymark.app.presentation.screens.edittask

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.RecurringDeleteScope
import com.daymark.app.domain.model.RecurringEditScope
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.TaskOccurrenceDetails
import com.daymark.app.domain.notification.HapticController
import com.daymark.app.domain.notification.HapticSignal
import com.daymark.app.domain.repository.TaskRepository
import com.daymark.app.domain.usecase.DeleteRecurringTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.EditRecurringResult
import com.daymark.app.domain.usecase.EditRecurringSeriesUseCase
import com.daymark.app.domain.usecase.EditRecurringTaskInput
import com.daymark.app.domain.usecase.UpdateTaskInput
import com.daymark.app.domain.usecase.UpdateTaskResult
import com.daymark.app.domain.usecase.UpdateTaskUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject

data class EditTaskUiState(
    val occurrenceId: String = "",
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val title: String = "",
    val description: String = "",
    val titleError: String? = null,
    val timeBlockError: String? = null,
    val priority: EisenhowerPriority = EisenhowerPriority.IMPORTANT_URGENT,
    val dueDate: LocalDate = LocalDate.of(2026, 12, 10),
    val startTime: LocalTime? = null,
    val endTime: LocalTime? = null,
    val dueTime: LocalTime? = null,
    val isOverdue: Boolean = false,
    val isLate: Boolean = false,
    val isRecurringOccurrence: Boolean = false,
    val repeatEnabled: Boolean = false,
    val recurrenceFrequency: RecurrenceFrequency = RecurrenceFrequency.NONE,
    val selectedWeekdays: Set<DayOfWeek> = setOf(DayOfWeek.THURSDAY),
    val dayOfMonth: Int = 10,
    val isLastDayOfMonth: Boolean = false,
    val editScope: RecurringEditScope = RecurringEditScope.THIS_OCCURRENCE,
    val reminderEnabled: Boolean = false,
    val reminderLeadTime: ReminderLeadTime = ReminderLeadTime.NONE,
    val hasUnsavedChanges: Boolean = false,
    val isSaving: Boolean = false,
    val completedActionToken: Long = 0L,
)

private data class InitialEditSnapshot(
    val title: String,
    val description: String,
    val priority: EisenhowerPriority,
    val dueDate: LocalDate,
    val startTime: LocalTime?,
    val endTime: LocalTime?,
    val dueTime: LocalTime?,
    val repeatEnabled: Boolean,
    val recurrenceFrequency: RecurrenceFrequency,
    val selectedWeekdays: Set<DayOfWeek>,
    val dayOfMonth: Int,
    val isLastDayOfMonth: Boolean,
    val editScope: RecurringEditScope,
    val reminderEnabled: Boolean,
    val reminderLeadTime: ReminderLeadTime,
)

@HiltViewModel
class EditTaskViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val taskRepository: TaskRepository,
    private val updateTaskUseCase: UpdateTaskUseCase,
    private val editRecurringSeriesUseCase: EditRecurringSeriesUseCase,
    private val deleteTaskUseCase: DeleteTaskUseCase,
    private val deleteRecurringTaskUseCase: DeleteRecurringTaskUseCase,
    private val classificationEngine: TaskClassificationEngine,
    private val hapticController: HapticController,
    private val timeProvider: DaymarkTimeProvider,
) : ViewModel() {

    private val occurrenceId: String = savedStateHandle.get<String>("taskId").orEmpty()

    private val _uiState = MutableStateFlow(EditTaskUiState(occurrenceId = occurrenceId))
    val uiState: StateFlow<EditTaskUiState> = _uiState.asStateFlow()
    private var initialSnapshot: InitialEditSnapshot? = null

    init {
        loadTask(occurrenceId)
    }

    private fun updateEditableState(transform: (EditTaskUiState) -> EditTaskUiState) {
        _uiState.update { current ->
            val updated = transform(current)
            val snap = initialSnapshot
            val dirty = if (snap == null) {
                false
            } else {
                updated.title != snap.title ||
                    updated.description != snap.description ||
                    updated.priority != snap.priority ||
                    updated.dueDate != snap.dueDate ||
                    updated.startTime != snap.startTime ||
                    updated.endTime != snap.endTime ||
                    updated.dueTime != snap.dueTime ||
                    updated.repeatEnabled != snap.repeatEnabled ||
                    updated.recurrenceFrequency != snap.recurrenceFrequency ||
                    updated.selectedWeekdays != snap.selectedWeekdays ||
                    updated.dayOfMonth != snap.dayOfMonth ||
                    updated.isLastDayOfMonth != snap.isLastDayOfMonth ||
                    updated.editScope != snap.editScope ||
                    updated.reminderEnabled != snap.reminderEnabled ||
                    updated.reminderLeadTime != snap.reminderLeadTime
            }
            val blockError = if (updated.startTime != null && updated.endTime != null &&
                updated.endTime.isBefore(updated.startTime)
            ) {
                "End time must be after or equal to start time"
            } else {
                null
            }
            updated.copy(
                hasUnsavedChanges = dirty,
                timeBlockError = blockError,
            )
        }
    }

    fun loadTask(id: String) {
        if (id.isBlank()) {
            _uiState.update { it.copy(isLoading = false, notFound = true) }
            return
        }
        viewModelScope.launch {
            val details = taskRepository.getOccurrenceDetails(id)
            if (details == null) {
                _uiState.update { it.copy(isLoading = false, notFound = true) }
                return@launch
            }
            val occ = details.occurrence
            val rule = details.seriesWithRule?.rule
            val rem = details.reminder
            val nowZoned = timeProvider.nowZoned()

            val loadedState = EditTaskUiState(
                occurrenceId = occ.id,
                isLoading = false,
                notFound = false,
                title = occ.title,
                description = occ.description,
                priority = occ.priority,
                dueDate = occ.dueDateLocal,
                startTime = occ.startTimeLocal,
                endTime = occ.endTimeLocal,
                dueTime = occ.dueTimeLocal,
                isOverdue = classificationEngine.isOverdueSchedule(occ.dueDateLocal, nowZoned) ||
                    occ.status == com.daymark.app.domain.model.OccurrenceStatus.MISSED,
                isLate = classificationEngine.isLate(occ, nowZoned),
                isRecurringOccurrence = occ.seriesId != null,
                repeatEnabled = rule != null && rule.isEnabled,
                recurrenceFrequency = rule?.frequency ?: RecurrenceFrequency.NONE,
                selectedWeekdays = rule?.selectedWeekdays?.ifEmpty { setOf(occ.dueDateLocal.dayOfWeek) }
                    ?: setOf(occ.dueDateLocal.dayOfWeek),
                dayOfMonth = rule?.dayOfMonth ?: occ.dueDateLocal.dayOfMonth,
                isLastDayOfMonth = rule?.isLastDayOfMonth ?: false,
                reminderEnabled = rem?.isEnabled == true && rem.leadTimeType != ReminderLeadTime.NONE,
                reminderLeadTime = rem?.leadTimeType ?: ReminderLeadTime.NONE,
            )
            initialSnapshot = InitialEditSnapshot(
                title = loadedState.title,
                description = loadedState.description,
                priority = loadedState.priority,
                dueDate = loadedState.dueDate,
                startTime = loadedState.startTime,
                endTime = loadedState.endTime,
                dueTime = loadedState.dueTime,
                repeatEnabled = loadedState.repeatEnabled,
                recurrenceFrequency = loadedState.recurrenceFrequency,
                selectedWeekdays = loadedState.selectedWeekdays,
                dayOfMonth = loadedState.dayOfMonth,
                isLastDayOfMonth = loadedState.isLastDayOfMonth,
                editScope = loadedState.editScope,
                reminderEnabled = loadedState.reminderEnabled,
                reminderLeadTime = loadedState.reminderLeadTime,
            )
            _uiState.value = loadedState
        }
    }

    fun updateTitle(value: String) {
        updateEditableState {
            it.copy(
                title = value,
                titleError = if (value.isNotBlank()) null else it.titleError,
            )
        }
    }

    fun updateDescription(value: String) {
        updateEditableState { it.copy(description = value) }
    }

    fun selectPriority(priority: EisenhowerPriority) {
        updateEditableState { it.copy(priority = priority) }
    }

    fun updateDueDate(date: LocalDate) {
        updateEditableState { state ->
            val now = timeProvider.nowZoned()
            state.copy(
                dueDate = date,
                dayOfMonth = date.dayOfMonth,
                isOverdue = classificationEngine.isOverdueSchedule(date, now),
                isLate = classificationEngine.isScheduleLate(date, state.endTime, state.dueTime, now),
            )
        }
    }

    fun updateStartTime(time: LocalTime?) {
        updateEditableState { it.copy(startTime = time) }
    }

    fun updateEndTime(time: LocalTime?) {
        updateEditableState { state ->
            val now = timeProvider.nowZoned()
            state.copy(
                endTime = time,
                isLate = classificationEngine.isScheduleLate(state.dueDate, time, state.dueTime, now),
            )
        }
    }

    fun updateDueTime(time: LocalTime?) {
        updateEditableState { state ->
            val now = timeProvider.nowZoned()
            state.copy(
                dueTime = time,
                isOverdue = classificationEngine.isOverdueSchedule(state.dueDate, now),
                isLate = classificationEngine.isScheduleLate(state.dueDate, state.endTime, time, now),
            )
        }
    }

    fun setRepeatEnabled(enabled: Boolean) {
        updateEditableState { state ->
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
        updateEditableState {
            it.copy(
                recurrenceFrequency = frequency,
                repeatEnabled = frequency != RecurrenceFrequency.NONE,
            )
        }
    }

    fun toggleWeekday(dayOfWeek: DayOfWeek) {
        updateEditableState { state ->
            val updated = if (dayOfWeek in state.selectedWeekdays) {
                if (state.selectedWeekdays.size > 1) state.selectedWeekdays - dayOfWeek else state.selectedWeekdays
            } else {
                state.selectedWeekdays + dayOfWeek
            }
            state.copy(selectedWeekdays = updated)
        }
    }

    fun selectDayOfMonth(day: Int) {
        updateEditableState { it.copy(dayOfMonth = day.coerceIn(1, 31), isLastDayOfMonth = false) }
    }

    fun setLastDayOfMonth(enabled: Boolean) {
        updateEditableState { it.copy(isLastDayOfMonth = enabled) }
    }

    fun selectEditScope(scope: RecurringEditScope) {
        updateEditableState { it.copy(editScope = scope) }
    }

    fun setReminderEnabled(enabled: Boolean) {
        updateEditableState {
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
        updateEditableState {
            it.copy(
                reminderLeadTime = leadTime,
                reminderEnabled = leadTime != ReminderLeadTime.NONE,
            )
        }
    }

    fun saveTask() {
        val current = _uiState.value
        if (current.isSaving || current.notFound) return
        if (current.title.isBlank()) {
            _uiState.update { it.copy(titleError = "Task title is required") }
            return
        }
        if (current.timeBlockError != null) {
            return
        }

        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            if (current.isRecurringOccurrence) {
                val recResult = editRecurringSeriesUseCase(
                    EditRecurringTaskInput(
                        occurrenceId = current.occurrenceId,
                        scope = current.editScope,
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
                        reminderEnabled = current.reminderEnabled,
                        reminderLeadTime = current.reminderLeadTime,
                    ),
                )
                when (recResult) {
                    EditRecurringResult.Success -> {
                        hapticController.perform(HapticSignal.TASK_SAVED)
                        _uiState.update {
                            it.copy(isSaving = false, completedActionToken = it.completedActionToken + 1L)
                        }
                    }
                    is EditRecurringResult.ValidationError -> _uiState.update {
                        it.copy(isSaving = false, titleError = recResult.message)
                    }
                    EditRecurringResult.NotFound -> _uiState.update {
                        it.copy(isSaving = false, notFound = true)
                    }
                }
            } else {
                val result = updateTaskUseCase(
                    UpdateTaskInput(
                        occurrenceId = current.occurrenceId,
                        title = current.title,
                        description = current.description,
                        priority = current.priority,
                        dueDateLocal = current.dueDate,
                        startTimeLocal = current.startTime,
                        endTimeLocal = current.endTime,
                        dueTimeLocal = current.dueTime,
                        reminderEnabled = current.reminderEnabled,
                        reminderLeadTime = current.reminderLeadTime,
                    ),
                )
                when (result) {
                    UpdateTaskResult.Success -> {
                        hapticController.perform(HapticSignal.TASK_SAVED)
                        _uiState.update {
                            it.copy(isSaving = false, completedActionToken = it.completedActionToken + 1L)
                        }
                    }
                    is UpdateTaskResult.ValidationError -> _uiState.update {
                        it.copy(isSaving = false, titleError = result.message)
                    }
                    UpdateTaskResult.NotFound -> _uiState.update {
                        it.copy(isSaving = false, notFound = true)
                    }
                }
            }
        }
    }

    fun deleteTask() {
        val id = _uiState.value.occurrenceId
        if (id.isBlank()) return
        viewModelScope.launch {
            deleteTaskUseCase(id)
            _uiState.update { it.copy(completedActionToken = it.completedActionToken + 1L) }
        }
    }

    fun deleteRecurringTask(scope: RecurringDeleteScope) {
        val id = _uiState.value.occurrenceId
        if (id.isBlank()) return
        viewModelScope.launch {
            deleteRecurringTaskUseCase(id, scope)
            _uiState.update { it.copy(completedActionToken = it.completedActionToken + 1L) }
        }
    }
}
