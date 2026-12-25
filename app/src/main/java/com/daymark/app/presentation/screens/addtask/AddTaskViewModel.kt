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
import com.daymark.app.domain.usecase.CreateTasksBatchResult
import com.daymark.app.domain.usecase.CreateTasksBatchUseCase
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
    val timeBlockError: String? = null,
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
    private val createTasksBatchUseCase: CreateTasksBatchUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<AddTaskUiState> = _uiState.asStateFlow()

    private val _mode = MutableStateFlow(AddTaskMode.SINGLE)
    val mode: StateFlow<AddTaskMode> = _mode.asStateFlow()

    private val _bulkState = MutableStateFlow(initialBulkState())
    val bulkState: StateFlow<BulkAddUiState> = _bulkState.asStateFlow()

    private fun initialBulkState(): BulkAddUiState {
        val today = timeProvider.todayLocal()
        return BulkAddUiState(
            sharedSelectedWeekdays = setOf(today.dayOfWeek),
            sharedDayOfMonth = today.dayOfMonth,
        )
    }

    fun selectMode(targetMode: AddTaskMode) {
        if (_bulkState.value.isSaving || _uiState.value.isSaving) return
        _mode.value = targetMode
    }

    fun updateBulkRawInput(raw: String) {
        _bulkState.update { it.copy(rawMultilineInput = raw, stageError = null) }
    }

    fun selectBulkSharedPriority(priority: EisenhowerPriority) {
        _bulkState.update { it.copy(sharedPriority = priority, stageError = null) }
    }

    fun selectBulkSharedDueDate(date: LocalDate) {
        _bulkState.update {
            it.copy(
                sharedDueDate = date,
                sharedSelectedWeekdays = if (it.sharedSelectedWeekdays.isEmpty()) setOf(date.dayOfWeek) else it.sharedSelectedWeekdays,
                sharedDayOfMonth = date.dayOfMonth,
                stageError = null,
            )
        }
    }

    fun selectBulkSharedDueTime(time: LocalTime?) {
        _bulkState.update { it.copy(sharedDueTime = time) }
    }

    fun setBulkSharedRepeatEnabled(enabled: Boolean) {
        _bulkState.update {
            it.copy(
                sharedRepeatEnabled = enabled,
                sharedRecurrenceFrequency = if (enabled && it.sharedRecurrenceFrequency == RecurrenceFrequency.NONE) {
                    RecurrenceFrequency.DAILY
                } else if (!enabled) {
                    RecurrenceFrequency.NONE
                } else {
                    it.sharedRecurrenceFrequency
                },
            )
        }
    }

    fun selectBulkSharedRecurrenceFrequency(frequency: RecurrenceFrequency) {
        _bulkState.update {
            it.copy(
                sharedRecurrenceFrequency = frequency,
                sharedRepeatEnabled = frequency != RecurrenceFrequency.NONE,
            )
        }
    }

    fun toggleBulkSharedWeekday(day: DayOfWeek) {
        _bulkState.update { state ->
            val updated = if (day in state.sharedSelectedWeekdays && state.sharedSelectedWeekdays.size > 1) {
                state.sharedSelectedWeekdays - day
            } else {
                state.sharedSelectedWeekdays + day
            }
            state.copy(sharedSelectedWeekdays = updated)
        }
    }

    fun selectBulkSharedDayOfMonth(day: Int) {
        _bulkState.update { it.copy(sharedDayOfMonth = day.coerceIn(1, 31), sharedIsLastDayOfMonth = false) }
    }

    fun setBulkSharedLastDayOfMonth(enabled: Boolean) {
        _bulkState.update { it.copy(sharedIsLastDayOfMonth = enabled) }
    }

    fun setBulkSharedReminderEnabled(enabled: Boolean) {
        _bulkState.update {
            it.copy(
                sharedReminderEnabled = enabled,
                sharedReminderLeadTime = if (enabled && it.sharedReminderLeadTime == ReminderLeadTime.NONE) {
                    ReminderLeadTime.FIFTEEN_MINUTES
                } else if (!enabled) {
                    ReminderLeadTime.NONE
                } else {
                    it.sharedReminderLeadTime
                },
            )
        }
    }

    fun selectBulkSharedReminderLeadTime(leadTime: ReminderLeadTime) {
        _bulkState.update {
            it.copy(
                sharedReminderLeadTime = leadTime,
                sharedReminderEnabled = leadTime != ReminderLeadTime.NONE,
            )
        }
    }

    fun goToBulkStage(target: BulkAddStage) {
        val current = _bulkState.value
        if (target.index > current.currentStage.index) {
            if (current.currentStage == BulkAddStage.ENTER_TASKS) {
                val parsed = BulkTaskParser.parseLines(current.rawMultilineInput)
                if (parsed.isEmpty()) {
                    _bulkState.update { it.copy(stageError = "Enter at least one non-empty task title.") }
                    return
                }
                if (parsed.size > MAX_BULK_TASKS) {
                    val excess = parsed.size - MAX_BULK_TASKS
                    _bulkState.update {
                        it.copy(
                            stageError = "Bulk Add supports up to $MAX_BULK_TASKS tasks per batch (you entered ${parsed.size}). Remove $excess line(s) or split into another batch."
                        )
                    }
                    return
                }
                _bulkState.update {
                    it.copy(
                        items = parsed,
                        currentStage = if (target == BulkAddStage.REVIEW) BulkAddStage.DEFAULTS else target,
                        stageError = null,
                    )
                }
                return
            }
            if (current.currentStage == BulkAddStage.DEFAULTS && target == BulkAddStage.REVIEW) {
                val items = current.items.ifEmpty { BulkTaskParser.parseLines(current.rawMultilineInput) }
                if (items.isEmpty()) {
                    _bulkState.update {
                        it.copy(
                            currentStage = BulkAddStage.ENTER_TASKS,
                            stageError = "Enter at least one non-empty task title.",
                        )
                    }
                    return
                }
                _bulkState.update {
                    it.copy(items = items, currentStage = BulkAddStage.REVIEW, stageError = null)
                }
                return
            }
        }
        _bulkState.update { it.copy(currentStage = target, stageError = null) }
    }

    fun goToNextBulkStage() {
        val current = _bulkState.value
        val next = BulkAddStage.entries.getOrNull(current.currentStage.index + 1) ?: return
        goToBulkStage(next)
    }

    fun goToPreviousBulkStage() {
        val current = _bulkState.value
        val prev = BulkAddStage.entries.getOrNull(current.currentStage.index - 1) ?: return
        _bulkState.update { it.copy(currentStage = prev, stageError = null) }
    }

    fun updateBulkItemTitle(itemId: String, title: String) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.id == itemId) {
                        item.copy(
                            title = title,
                            validationError = if (title.trim().isEmpty()) "Title is required." else null,
                        )
                    } else item
                },
                stageError = null,
            )
        }
    }

    fun updateBulkItemDescription(itemId: String, description: String) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map { if (it.id == itemId) it.copy(description = description) else it }
            )
        }
    }

    fun removeBulkItem(itemId: String) {
        _bulkState.update { state ->
            state.copy(items = state.items.filterNot { it.id == itemId }, stageError = null)
        }
    }

    fun toggleBulkItemExpanded(itemId: String) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map { if (it.id == itemId) it.copy(isExpanded = !it.isExpanded) else it }
            )
        }
    }

    fun setBulkItemPriorityOverride(itemId: String, priority: EisenhowerPriority?) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map { if (it.id == itemId) it.copy(priorityOverride = priority, validationError = null) else it },
                stageError = null,
            )
        }
    }

    fun setBulkItemDueDateOverride(itemId: String, date: LocalDate?) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map { if (it.id == itemId) it.copy(dueDateOverride = date, validationError = null) else it },
                stageError = null,
            )
        }
    }

    fun setBulkItemDueTimeOverride(itemId: String, time: LocalTime?, forceAllDay: Boolean) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map {
                    if (it.id == itemId) it.copy(dueTimeOverride = time, forceAllDayOverride = forceAllDay) else it
                },
            )
        }
    }

    fun setBulkItemRecurrenceOverride(itemId: String, frequency: RecurrenceFrequency?) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map {
                    if (it.id == itemId) {
                        it.copy(
                            recurrenceFrequencyOverride = frequency,
                            selectedWeekdaysOverride = if (frequency == RecurrenceFrequency.WEEKLY) {
                                it.selectedWeekdaysOverride ?: state.sharedSelectedWeekdays
                            } else {
                                null
                            },
                            dayOfMonthOverride = if (frequency == RecurrenceFrequency.MONTHLY) {
                                it.dayOfMonthOverride ?: state.sharedDayOfMonth
                            } else {
                                null
                            },
                            isLastDayOfMonthOverride = if (frequency == RecurrenceFrequency.MONTHLY) {
                                it.isLastDayOfMonthOverride ?: state.sharedIsLastDayOfMonth
                            } else {
                                null
                            },
                        )
                    } else it
                },
            )
        }
    }

    fun toggleBulkItemWeekdayOverride(itemId: String, day: DayOfWeek) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.id == itemId) {
                        val base = item.selectedWeekdaysOverride ?: state.sharedSelectedWeekdays
                        val updated = if (day in base && base.size > 1) base - day else base + day
                        item.copy(
                            recurrenceFrequencyOverride = RecurrenceFrequency.WEEKLY,
                            selectedWeekdaysOverride = updated,
                        )
                    } else item
                },
            )
        }
    }

    fun setBulkItemDayOfMonthOverride(itemId: String, day: Int) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map {
                    if (it.id == itemId) {
                        it.copy(
                            recurrenceFrequencyOverride = RecurrenceFrequency.MONTHLY,
                            dayOfMonthOverride = day.coerceIn(1, 31),
                            isLastDayOfMonthOverride = false,
                        )
                    } else it
                },
            )
        }
    }

    fun setBulkItemLastDayOverride(itemId: String, enabled: Boolean) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map {
                    if (it.id == itemId) {
                        it.copy(
                            recurrenceFrequencyOverride = RecurrenceFrequency.MONTHLY,
                            isLastDayOfMonthOverride = enabled,
                        )
                    } else it
                },
            )
        }
    }

    fun clearBulkItemOverrides(itemId: String) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map {
                    if (it.id == itemId) {
                        it.copy(
                            priorityOverride = null,
                            dueDateOverride = null,
                            dueTimeOverride = null,
                            forceAllDayOverride = false,
                            recurrenceFrequencyOverride = null,
                            selectedWeekdaysOverride = null,
                            dayOfMonthOverride = null,
                            isLastDayOfMonthOverride = null,
                            reminderLeadTimeOverride = null,
                        )
                    } else it
                },
            )
        }
    }

    fun setBulkItemReminderOverride(itemId: String, leadTime: ReminderLeadTime?) {
        _bulkState.update { state ->
            state.copy(
                items = state.items.map {
                    if (it.id == itemId) it.copy(reminderLeadTimeOverride = leadTime) else it
                },
            )
        }
    }

    fun saveBulkTasks() {
        val current = _bulkState.value
        if (current.isSaving) return
        if (current.items.isEmpty()) {
            _bulkState.update { it.copy(stageError = "Add at least one task before creating.") }
            return
        }
        if (current.items.size > MAX_BULK_TASKS) {
            val excess = current.items.size - MAX_BULK_TASKS
            _bulkState.update {
                it.copy(
                    stageError = "Bulk Add supports up to $MAX_BULK_TASKS tasks per batch (you have ${current.items.size}). Remove $excess task(s) before creating."
                )
            }
            return
        }

        // Validate explicit priority & due date per item (never silently assign arbitrary values)
        val errors = linkedMapOf<Int, String>()
        val inputs = mutableListOf<CreateTaskInput>()
        current.items.forEachIndexed { idx, item ->
            val priority = item.priorityOverride ?: current.sharedPriority
            val dueDate = item.dueDateOverride ?: current.sharedDueDate
            val dueTime = when {
                item.forceAllDayOverride -> null
                item.dueTimeOverride != null -> item.dueTimeOverride
                else -> current.sharedDueTime
            }
            val frequency = item.recurrenceFrequencyOverride
                ?: if (current.sharedRepeatEnabled) current.sharedRecurrenceFrequency else RecurrenceFrequency.NONE
            val reminderLead = item.reminderLeadTimeOverride
                ?: if (current.sharedReminderEnabled) current.sharedReminderLeadTime else ReminderLeadTime.NONE

            when {
                item.title.trim().isEmpty() -> errors[idx] = "Title is required."
                priority == null -> errors[idx] = "Select a priority (shared default or override)."
                dueDate == null -> errors[idx] = "Select a due date (shared default or override)."
                else -> {
                    inputs.add(
                        CreateTaskInput(
                            title = item.title,
                            description = item.description,
                            priority = priority,
                            dueDateLocal = dueDate,
                            dueTimeLocal = dueTime,
                            recurrenceFrequency = frequency,
                            selectedWeekdays = if (frequency == RecurrenceFrequency.WEEKLY) {
                                (item.selectedWeekdaysOverride ?: current.sharedSelectedWeekdays)
                                    .ifEmpty { setOf(dueDate.dayOfWeek) }
                            } else {
                                emptySet()
                            },
                            dayOfMonth = if (frequency == RecurrenceFrequency.MONTHLY &&
                                !(item.isLastDayOfMonthOverride ?: current.sharedIsLastDayOfMonth)
                            ) {
                                item.dayOfMonthOverride ?: current.sharedDayOfMonth
                            } else {
                                null
                            },
                            isLastDayOfMonth = frequency == RecurrenceFrequency.MONTHLY &&
                                (item.isLastDayOfMonthOverride ?: current.sharedIsLastDayOfMonth),
                            reminderLeadTime = reminderLead,
                            reminderEnabled = reminderLead != ReminderLeadTime.NONE,
                        )
                    )
                }
            }
        }

        if (errors.isNotEmpty()) {
            _bulkState.update { state ->
                state.copy(
                    items = state.items.mapIndexed { idx, item ->
                        item.copy(validationError = errors[idx])
                    },
                    stageError = "Fix ${errors.size} task(s) before creating.",
                )
            }
            return
        }

        _bulkState.update { it.copy(isSaving = true, stageError = null) }
        viewModelScope.launch {
            when (val result = createTasksBatchUseCase(inputs)) {
                is CreateTasksBatchResult.Success -> {
                    hapticController.perform(HapticSignal.TASK_SAVED)
                    val baseMsg = if (result.createdCount == 1) {
                        "Created 1 task"
                    } else {
                        "Created ${result.createdCount} tasks"
                    }
                    val fullMsg = if (result.failedReminderCount > 0) {
                        "$baseMsg (${result.failedReminderCount} reminder(s) could not be scheduled)"
                    } else {
                        baseMsg
                    }
                    val nextToken = _bulkState.value.savedEventToken + 1L
                    _bulkState.value = initialBulkState().copy(
                        savedCount = result.createdCount,
                        savedMessage = fullMsg,
                        savedEventToken = nextToken,
                    )
                }

                is CreateTasksBatchResult.ValidationError -> {
                    _bulkState.update { state ->
                        state.copy(
                            isSaving = false,
                            items = state.items.mapIndexed { idx, item ->
                                item.copy(validationError = result.itemErrors[idx])
                            },
                            stageError = result.message,
                        )
                    }
                }

                is CreateTasksBatchResult.TransactionFailure -> {
                    _bulkState.update { state ->
                        state.copy(
                            isSaving = false,
                            stageError = result.message,
                        )
                    }
                }
            }
        }
    }

    fun resetBulkForm() {
        val currentToken = _bulkState.value.savedEventToken
        _bulkState.value = initialBulkState().copy(savedEventToken = currentToken)
    }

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
        _uiState.update { state ->
            state.copy(
                startTime = time,
                timeBlockError = computeTimeBlockError(time, state.endTime),
            )
        }
    }

    fun updateEndTime(time: LocalTime?) {
        _uiState.update { state ->
            state.copy(
                endTime = time,
                timeBlockError = computeTimeBlockError(state.startTime, time),
            )
        }
    }

    private fun computeTimeBlockError(start: LocalTime?, end: LocalTime?): String? =
        if (start != null && end != null && end.isBefore(start)) {
            "End time must be after or equal to start time"
        } else {
            null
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
        if (current.timeBlockError != null) {
            _uiState.update { it.copy(currentStage = AddTaskStage.SCHEDULE) }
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
