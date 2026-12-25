package com.daymark.app.presentation.screens.upcoming

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.core.datetime.AppClockTicker
import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.DeadlineCountdown
import com.daymark.app.domain.engine.DeadlineCountdownFormatter
import com.daymark.app.domain.engine.PriorityEngine
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.RecurrenceRule
import com.daymark.app.domain.model.RecurringDeleteScope
import com.daymark.app.domain.model.TaskItem
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskSection
import com.daymark.app.domain.repository.RecurrenceRepository
import com.daymark.app.domain.repository.TaskRepository
import com.daymark.app.domain.usecase.ArchiveTaskUseCase
import com.daymark.app.domain.usecase.CompleteTaskUseCase
import com.daymark.app.domain.usecase.DeleteRecurringTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.RescheduleTaskUseCase
import com.daymark.app.domain.usecase.UndoCompletionUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

sealed interface UpcomingEntry {
    val stableKey: String
    val representativeTask: TaskItem

    data class SingleTask(
        val task: TaskItem,
    ) : UpcomingEntry {
        override val stableKey: String = "single-${task.id}"
        override val representativeTask: TaskItem = task
    }

    data class RecurringSeriesGroup(
        val seriesId: String,
        val rootSeriesId: String?,
        val frequencyLabel: String,
        val nextOccurrence: TaskItem,
        val additionalOccurrences: List<TaskItem>,
        val isExpanded: Boolean,
    ) : UpcomingEntry {
        override val stableKey: String = "series-$seriesId"
        override val representativeTask: TaskItem = nextOccurrence
        val additionalCount: Int = additionalOccurrences.size
    }
}

data class UpcomingDayGroup(
    val date: LocalDate,
    val headerLabel: String,
    val entries: List<UpcomingEntry>,
    val tasks: List<TaskItem> = entries.map { it.representativeTask },
)

data class UpcomingUiState(
    val groups: List<UpcomingDayGroup> = emptyList(),
    val countdownsByTaskId: Map<String, DeadlineCountdown> = emptyMap(),
    val lastCompletedTaskId: String? = null,
    val lastCompletedTaskTitle: String? = null,
) {
    fun findTaskById(taskId: String): TaskItem? {
        for (group in groups) {
            for (entry in group.entries) {
                when (entry) {
                    is UpcomingEntry.SingleTask -> if (entry.task.id == taskId) return entry.task
                    is UpcomingEntry.RecurringSeriesGroup -> {
                        if (entry.nextOccurrence.id == taskId) return entry.nextOccurrence
                        entry.additionalOccurrences.firstOrNull { it.id == taskId }?.let { return it }
                    }
                }
            }
        }
        return null
    }
}

private data class UpcomingSnackbar(
    val id: String? = null,
    val title: String? = null,
)

@HiltViewModel
class UpcomingViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    recurrenceRepository: RecurrenceRepository,
    private val completeTaskUseCase: CompleteTaskUseCase,
    private val undoCompletionUseCase: UndoCompletionUseCase,
    private val rescheduleTaskUseCase: RescheduleTaskUseCase,
    private val archiveTaskUseCase: ArchiveTaskUseCase,
    private val deleteTaskUseCase: DeleteTaskUseCase,
    private val deleteRecurringTaskUseCase: DeleteRecurringTaskUseCase,
    private val classificationEngine: TaskClassificationEngine,
    private val priorityEngine: PriorityEngine,
    private val timeProvider: DaymarkTimeProvider,
    private val countdownFormatter: DeadlineCountdownFormatter = DeadlineCountdownFormatter(classificationEngine),
    private val appClockTicker: AppClockTicker = AppClockTicker(),
) : ViewModel() {

    private val snackbarState = MutableStateFlow(UpcomingSnackbar())
    private val inFlightCompletions = mutableSetOf<String>()
    private val inFlightUndos = mutableSetOf<String>()
    private val taskMutationMutexes = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(taskId: String): Mutex =
        taskMutationMutexes.getOrPut(taskId) { Mutex() }
    private val expandedSeriesIds = MutableStateFlow<Set<String>>(emptySet())
    private val dayHeaderFormat = DateTimeFormatter.ofPattern("EEE, MMM d")

    val uiState: StateFlow<UpcomingUiState> = combine(
        taskRepository.observeActiveOccurrences(),
        recurrenceRepository.observeAllSeriesWithRules(),
        expandedSeriesIds,
        snackbarState,
        appClockTicker.tick,
    ) { occurrences, seriesWithRules, expandedIds, snack, _ ->
        val nowZoned = timeProvider.nowZoned()
        val today = nowZoned.toLocalDate()
        val rulesBySeriesId = seriesWithRules.associateBy(
            keySelector = { it.series.id },
            valueTransform = { it.rule },
        )

        val classified = classificationEngine.classifyAll(occurrences, nowZoned)
        val upcomingOccurrences = classified.upcoming
        val occurrenceById = upcomingOccurrences.associateBy { it.id }

        val oneTimeEntries = upcomingOccurrences
            .filter { it.seriesId == null }
            .map { occ -> UpcomingEntry.SingleTask(occ.toUpcomingTaskItem(rule = null)) }

        val recurringEntries = upcomingOccurrences
            .filter { it.seriesId != null }
            .groupBy { it.seriesId!! }
            .map { (seriesId, seriesOccurrences) ->
                val sortedChronologically = seriesOccurrences.sortedWith(
                    compareBy<TaskOccurrence> { it.dueDateLocal }
                        .thenBy { it.dueTimeLocal ?: LocalTime.MAX }
                        .thenBy { it.createdAtEpochMs },
                )
                val rule = rulesBySeriesId[seriesId]
                val mapped = sortedChronologically.map { it.toUpcomingTaskItem(rule) }
                val nextItem = mapped.first()
                UpcomingEntry.RecurringSeriesGroup(
                    seriesId = seriesId,
                    rootSeriesId = sortedChronologically.first().rootSeriesId,
                    frequencyLabel = formatRecurrenceLabel(rule),
                    nextOccurrence = nextItem,
                    additionalOccurrences = mapped.drop(1),
                    isExpanded = seriesId in expandedIds,
                )
            }

        val allEntries = oneTimeEntries + recurringEntries
        val sortedByPriorityAndDate = allEntries.sortedWith { a, b ->
            val occA = occurrenceById[a.representativeTask.id]
            val occB = occurrenceById[b.representativeTask.id]
            if (occA != null && occB != null) {
                val ranked = priorityEngine.sortTasks(listOf(occA, occB))
                if (ranked.first().id == occA.id) -1 else 1
            } else {
                a.representativeTask.dueDate.compareTo(b.representativeTask.dueDate)
            }
        }

        val groups = sortedByPriorityAndDate
            .groupBy { it.representativeTask.dueDate }
            .toSortedMap()
            .map { (date, entriesForDate) ->
                val label = when (date) {
                    today.plusDays(1) -> "Tomorrow · ${date.format(dayHeaderFormat)}"
                    else -> date.format(dayHeaderFormat)
                }
                UpcomingDayGroup(
                    date = date,
                    headerLabel = label,
                    entries = entriesForDate,
                )
            }

        val countdownsByTaskId = upcomingOccurrences.associate { occ ->
            occ.id to countdownFormatter.formatForOccurrence(occ, nowZoned)
        }

        UpcomingUiState(
            groups = groups,
            countdownsByTaskId = countdownsByTaskId,
            lastCompletedTaskId = snack.id,
            lastCompletedTaskTitle = snack.title,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UpcomingUiState(),
    )

    fun toggleSeriesExpanded(seriesId: String) {
        expandedSeriesIds.update { current ->
            if (seriesId in current) current - seriesId else current + seriesId
        }
    }

    fun completeTask(taskId: String) {
        if (!inFlightCompletions.add(taskId)) return
        viewModelScope.launch {
            try {
                mutexFor(taskId).withLock {
                    val task = taskRepository.getOccurrenceById(taskId)
                    if (completeTaskUseCase(taskId) && task != null) {
                        snackbarState.value = UpcomingSnackbar(id = taskId, title = task.title)
                    }
                }
            } finally {
                inFlightCompletions.remove(taskId)
            }
        }
    }

    fun undoCompletion(taskId: String) {
        if (!inFlightUndos.add(taskId)) return
        viewModelScope.launch {
            try {
                mutexFor(taskId).withLock {
                    undoCompletionUseCase(taskId)
                    snackbarState.value = UpcomingSnackbar()
                }
            } finally {
                inFlightUndos.remove(taskId)
            }
        }
    }

    fun rescheduleTask(taskId: String, preset: String) {
        viewModelScope.launch {
            val today = timeProvider.todayLocal()
            val (newDate, newTime) = when (preset) {
                "today" -> today to LocalTime.of(17, 0)
                "tomorrow" -> today.plusDays(1) to LocalTime.of(9, 0)
                "nextweek" -> today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) to LocalTime.of(10, 0)
                "notime" -> today to null
                else -> return@launch
            }
            rescheduleTaskUseCase(taskId, newDate, newTime)
        }
    }

    fun archiveTask(taskId: String) {
        viewModelScope.launch {
            archiveTaskUseCase(taskId)
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            deleteTaskUseCase(taskId)
        }
    }

    fun deleteRecurringTask(taskId: String, scope: RecurringDeleteScope) {
        viewModelScope.launch {
            deleteRecurringTaskUseCase(taskId, scope)
        }
    }

    fun dismissSnackbar() {
        snackbarState.value = UpcomingSnackbar()
    }

    private fun TaskOccurrence.toUpcomingTaskItem(rule: RecurrenceRule?): TaskItem = TaskItem(
        id = id,
        title = title,
        description = description,
        priority = priority,
        dueDate = dueDateLocal,
        startTime = startTimeLocal,
        endTime = endTimeLocal,
        dueTime = dueTimeLocal,
        section = TaskSection.UPCOMING,
        recurrenceFrequency = rule?.frequency
            ?: if (seriesId != null) RecurrenceFrequency.DAILY else RecurrenceFrequency.NONE,
        recurrenceInterval = rule?.interval ?: 1,
        selectedWeekdays = rule?.selectedWeekdays ?: emptySet(),
        dayOfMonth = rule?.dayOfMonth ?: dueDateLocal.dayOfMonth,
        isLastDayOfMonth = rule?.isLastDayOfMonth ?: false,
        isRecurringOccurrence = seriesId != null,
        seriesId = seriesId,
        rootSeriesId = rootSeriesId,
    )

    private fun formatRecurrenceLabel(rule: RecurrenceRule?): String {
        if (rule == null) return "Recurring"
        return when (rule.frequency) {
            RecurrenceFrequency.DAILY -> if (rule.interval > 1) "Every ${rule.interval} days" else "Daily"
            RecurrenceFrequency.WEEKLY -> {
                val days = rule.selectedWeekdays.sortedBy { it.value }.joinToString(", ") {
                    it.name.take(3).lowercase().replaceFirstChar(Char::uppercase)
                }
                if (rule.interval > 1) "Every ${rule.interval} wks ($days)" else "Weekly ($days)"
            }
            RecurrenceFrequency.MONTHLY -> {
                val dom = if (rule.isLastDayOfMonth) "last day" else "day ${rule.dayOfMonth ?: rule.startDateLocal.dayOfMonth}"
                if (rule.interval > 1) "Every ${rule.interval} mos ($dom)" else "Monthly ($dom)"
            }
            RecurrenceFrequency.NONE -> "Recurring"
        }
    }
}
