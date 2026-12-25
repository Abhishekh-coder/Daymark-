package com.daymark.app.presentation.screens.dashboard

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.core.datetime.AppClockTicker
import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.DeadlineCountdown
import com.daymark.app.domain.engine.DeadlineCountdownFormatter
import com.daymark.app.domain.engine.PriorityEngine
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.RecurringDeleteScope
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.TaskItem
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskSection
import com.daymark.app.domain.notification.HapticController
import com.daymark.app.domain.notification.HapticSignal
import com.daymark.app.domain.profile.ProfilePhotoStorage
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.repository.TaskRepository
import com.daymark.app.domain.usecase.ArchiveTaskUseCase
import com.daymark.app.domain.usecase.CompleteTaskUseCase
import com.daymark.app.domain.usecase.DeleteRecurringTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.GenerateHorizonOccurrencesUseCase
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import com.daymark.app.domain.usecase.RescheduleTaskUseCase
import com.daymark.app.domain.usecase.UndoCompletionUseCase
import com.daymark.app.presentation.components.DashboardTaskCardModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

data class DashboardUiState(
    val dateLabel: String = "",
    val profileName: String = "",
    val profileInitials: String = "DM",
    val profilePhotoUri: String? = null,
    val overdueTasks: List<TaskItem> = emptyList(),
    val todayTasks: List<TaskItem> = emptyList(),
    val completedTasks: List<TaskItem> = emptyList(),
    val overdueTaskCards: List<DashboardTaskCardModel> = emptyList(),
    val todayTaskCards: List<DashboardTaskCardModel> = emptyList(),
    val completedTaskCards: List<DashboardTaskCardModel> = emptyList(),
    val scheduledTodayCount: Int = 0,
    val completedTodayCount: Int = 0,
    val pendingTodayCount: Int = 0,
    val overdueCount: Int = 0,
    val completionPercent: Int = 0,
    val lastCompletedTaskTitle: String? = null,
    val lastCompletedTaskId: String? = null,
) {
    fun findTaskById(taskId: String): TaskItem? =
        overdueTasks.firstOrNull { it.id == taskId }
            ?: todayTasks.firstOrNull { it.id == taskId }
            ?: completedTasks.firstOrNull { it.id == taskId }
}

private data class DashboardSnackbarState(
    val lastCompletedTaskId: String? = null,
    val lastCompletedTaskTitle: String? = null,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    preferencesRepository: PreferencesRepository,
    private val completeTaskUseCase: CompleteTaskUseCase,
    private val undoCompletionUseCase: UndoCompletionUseCase,
    private val rescheduleTaskUseCase: RescheduleTaskUseCase,
    private val archiveTaskUseCase: ArchiveTaskUseCase,
    private val deleteTaskUseCase: DeleteTaskUseCase,
    private val deleteRecurringTaskUseCase: DeleteRecurringTaskUseCase,
    private val generateHorizonOccurrencesUseCase: GenerateHorizonOccurrencesUseCase,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val hapticController: HapticController,
    private val classificationEngine: TaskClassificationEngine,
    private val priorityEngine: PriorityEngine,
    private val timeProvider: DaymarkTimeProvider,
    private val profilePhotoStorage: ProfilePhotoStorage,
    private val dispatchers: AppDispatchers = AppDispatchers(),
    private val countdownFormatter: DeadlineCountdownFormatter = DeadlineCountdownFormatter(classificationEngine),
    private val appClockTicker: AppClockTicker = AppClockTicker(),
) : ViewModel() {

    private val snackbarState = MutableStateFlow(DashboardSnackbarState())
    private val inFlightCompletions = mutableSetOf<String>()
    private val inFlightUndos = mutableSetOf<String>()
    private val taskMutationMutexes = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(taskId: String): Mutex =
        taskMutationMutexes.getOrPut(taskId) { Mutex() }

    private val headerDateFormatter = HEADER_DATE_FORMATTER
    private val completedTimeFormatter = TIME_FORMATTER

    val uiState: StateFlow<DashboardUiState> = combine(
        taskRepository.observeActiveOccurrences(),
        preferencesRepository.observePreferences(),
        snackbarState,
        appClockTicker.tick,
    ) { occurrences, prefs, snackbar, _ ->
        val nowZoned = timeProvider.nowZoned()
        val classified = classificationEngine.classifyAll(occurrences, nowZoned)
        val ranked = priorityEngine.rankSections(classified)
        val zoneId = nowZoned.zone

        val initials = prefs.profileDisplayName
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifBlank { "DM" }

        val overdueCountdowns = ranked.overdue.associate { it.id to countdownFormatter.formatForOccurrence(it, nowZoned) }
        val todayCountdowns = ranked.today.associate { it.id to countdownFormatter.formatForOccurrence(it, nowZoned) }

        val overdueItems = ranked.overdue.map { it.toPresentationItem(TaskSection.OVERDUE, zoneId) }
        val todayItems = ranked.today.map { it.toPresentationItem(TaskSection.TODAY, zoneId) }
        val completedItems = ranked.completedToday.map { it.toPresentationItem(TaskSection.COMPLETED, zoneId) }

        DashboardUiState(
            dateLabel = nowZoned.toLocalDate().format(headerDateFormatter),
            profileName = prefs.profileDisplayName,
            profileInitials = initials,
            profilePhotoUri = prefs.profilePhotoUri,
            overdueTasks = overdueItems,
            todayTasks = todayItems,
            completedTasks = completedItems,
            overdueTaskCards = overdueItems.map { it.toCardModel(overdueCountdowns[it.id]) },
            todayTaskCards = todayItems.map { it.toCardModel(todayCountdowns[it.id]) },
            completedTaskCards = completedItems.map { it.toCardModel(DeadlineCountdown.None) },
            scheduledTodayCount = ranked.scheduledTodayCount,
            completedTodayCount = ranked.completedTodayCount,
            pendingTodayCount = ranked.pendingTodayCount,
            overdueCount = ranked.overdueCount,
            completionPercent = ranked.todayCompletionPercent,
            lastCompletedTaskId = snackbar.lastCompletedTaskId,
            lastCompletedTaskTitle = snackbar.lastCompletedTaskTitle,
        )
    }.flowOn(dispatchers.default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState(
            dateLabel = timeProvider.nowZoned().toLocalDate().format(headerDateFormatter),
        ),
    )

    init {
        refreshTimeClassification()
    }

    fun refreshTimeClassification() {
        appClockTicker.emitTick()
        viewModelScope.launch(dispatchers.io) {
            generateHorizonOccurrencesUseCase()
            reconcileStrictTrackingUseCase()
            reconcileRemindersUseCase.reconcileAllReminders()
        }
    }

    /**
     * Lightweight minute/clock tick handler: emits on the shared [AppClockTicker] only,
     * with zero Room writes, zero WorkManager jobs, and zero horizon/tracking churn.
     */
    fun onMinuteTick() {
        appClockTicker.emitTick()
    }

    fun currentEpochMs(): Long = timeProvider.nowInstantEpochMs()

    suspend fun decodeAvatarBitmap(uriString: String?): Bitmap? =
        profilePhotoStorage.decodeAvatarBitmap(uriString) as? Bitmap

    fun completeTask(taskId: String) {
        if (!inFlightCompletions.add(taskId)) return
        viewModelScope.launch {
            try {
                mutexFor(taskId).withLock {
                    val task = taskRepository.getOccurrenceById(taskId)
                    val changed = completeTaskUseCase(taskId)
                    if (changed && task != null) {
                        hapticController.perform(HapticSignal.TASK_COMPLETED)
                        snackbarState.value = DashboardSnackbarState(
                            lastCompletedTaskId = taskId,
                            lastCompletedTaskTitle = task.title,
                        )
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
                    val undone = undoCompletionUseCase(taskId)
                    if (undone) {
                        hapticController.perform(HapticSignal.ACTION_UNDONE)
                    }
                    snackbarState.value = DashboardSnackbarState()
                }
            } finally {
                inFlightUndos.remove(taskId)
            }
        }
    }

    fun dismissUndoBanner() {
        snackbarState.value = DashboardSnackbarState()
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

    private fun TaskOccurrence.toPresentationItem(section: TaskSection, zoneId: ZoneId): TaskItem {
        val completedAtStr = completedAtEpochMs?.let {
            Instant.ofEpochMilli(it).atZone(zoneId).toLocalTime().format(completedTimeFormatter)
        }
        return TaskItem(
            id = id,
            title = title,
            description = description,
            priority = priority,
            dueDate = dueDateLocal,
            startTime = startTimeLocal,
            endTime = endTimeLocal,
            dueTime = dueTimeLocal,
            section = section,
            recurrenceFrequency = if (seriesId != null) RecurrenceFrequency.DAILY else RecurrenceFrequency.NONE,
            reminderLeadTime = ReminderLeadTime.NONE,
            completedAtLabel = completedAtStr,
            isRecurringOccurrence = seriesId != null,
            completedLate = status == OccurrenceStatus.COMPLETED_LATE,
            seriesId = seriesId,
            rootSeriesId = rootSeriesId,
        )
    }

    private fun TaskItem.toCardModel(countdown: DeadlineCountdown? = null): DashboardTaskCardModel {
        val dueLabel = buildString {
            append(dueDate.format(CARD_DATE_FORMATTER))
            append(" · ")
            if (dueTime != null) {
                append(dueTime.format(TIME_FORMATTER))
            } else {
                append("No time")
            }
        }
        val completedSubtitle = completedAtLabel?.takeIf { it.isNotBlank() }?.let { time ->
            if (completedLate) "Done at $time · Late" else "Done at $time"
        }
        return DashboardTaskCardModel(
            id = id,
            title = title,
            priority = priority,
            dueDateTimeLabel = dueLabel,
            isRecurringOccurrence = isRecurringOccurrence,
            isLate = countdown is DeadlineCountdown.Late,
            countdownLabel = countdown?.label,
            isCountdownOverdue = countdown is DeadlineCountdown.Overdue,
            isCountdownLate = countdown is DeadlineCountdown.Late,
            completedAtSubtitle = completedSubtitle,
            completedLate = completedLate,
        )
    }

    private companion object {
        val HEADER_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy")
        val CARD_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")
        val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}
