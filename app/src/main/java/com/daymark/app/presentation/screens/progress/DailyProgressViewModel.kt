package com.daymark.app.presentation.screens.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.DailyPerformanceBar
import com.daymark.app.domain.engine.ProgressEngine
import com.daymark.app.domain.repository.AnalyticsRepository
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.repository.TaskRepository
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class DailyProgressUiState(
    val dateBadge: String = "",
    val todayCompletionPercent: Int = 0,
    val scheduledTodayCount: Int = 0,
    val completedTodayCount: Int = 0,
    val pendingTodayCount: Int = 0,
    val missedTodayCount: Int = 0,
    val priorDayOverdueCompletedTodayCount: Int = 0,
    val dailyTaskTarget: Int = 6,
    val sevenDayBars: List<DailyPerformanceBar> = emptyList(),
    val sevenDayAveragePercent: Int = 0,
    val weekRatioText: String = "0 / 0",
    val weekCompletionPercent: Int = 0,
    val monthLabel: String = "",
    val monthRatioText: String = "0 / 0",
    val monthCompletionPercent: Int = 0,
)

@HiltViewModel
class DailyProgressViewModel @Inject constructor(
    taskRepository: TaskRepository,
    analyticsRepository: AnalyticsRepository,
    preferencesRepository: PreferencesRepository,
    private val progressEngine: ProgressEngine,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
) : ViewModel() {

    private val timeTick = MutableStateFlow(0L)
    private val badgeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)

    val uiState: StateFlow<DailyProgressUiState> = combine(
        taskRepository.observeAllOccurrencesIncludingArchived(),
        analyticsRepository.observeAllEvents(),
        analyticsRepository.observeAllSnapshots(),
        preferencesRepository.observePreferences(),
        timeTick,
    ) { occurrences, events, snapshots, prefs, _ ->
        val nowZoned = timeProvider.nowZoned()
        val summary = progressEngine.computeProgressSummary(
            occurrencesIncludingArchived = occurrences,
            allEvents = events,
            persistedSnapshots = snapshots,
            dailyTaskTarget = prefs.dailyTaskTarget,
            nowZoned = nowZoned,
        )
        DailyProgressUiState(
            dateBadge = summary.todayDate.format(badgeFormatter),
            todayCompletionPercent = summary.todayCompletionPercent,
            scheduledTodayCount = summary.todayScheduledCount,
            completedTodayCount = summary.todayCompletedCount,
            pendingTodayCount = summary.todayPendingCount,
            missedTodayCount = summary.todayMissedCount,
            priorDayOverdueCompletedTodayCount = summary.priorDayOverdueCompletedTodayCount,
            dailyTaskTarget = summary.dailyTaskTarget,
            sevenDayBars = summary.sevenDayBars,
            sevenDayAveragePercent = summary.sevenDayAveragePercent,
            weekRatioText = "${summary.weekCompletedCount} / ${summary.weekScheduledCount}",
            weekCompletionPercent = summary.weekCompletionPercent,
            monthLabel = summary.monthLabel,
            monthRatioText = "${summary.monthCompletedCount} / ${summary.monthScheduledCount}",
            monthCompletionPercent = summary.monthCompletionPercent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DailyProgressUiState(
            dateBadge = timeProvider.todayLocal().format(badgeFormatter),
            monthLabel = timeProvider.todayLocal().month.name,
        ),
    )

    init {
        refresh()
    }

    fun refresh() {
        timeTick.update { it + 1L }
        viewModelScope.launch {
            reconcileStrictTrackingUseCase()
        }
    }
}
