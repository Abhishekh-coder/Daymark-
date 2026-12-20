package com.daymark.app.presentation.screens.archive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.domain.model.ArchivedTaskItem
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurringDeleteScope
import com.daymark.app.domain.repository.TaskRepository
import com.daymark.app.domain.usecase.DeleteRecurringTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.RestoreTaskUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@HiltViewModel
class TaskArchiveViewModel @Inject constructor(
    taskRepository: TaskRepository,
    private val restoreTaskUseCase: RestoreTaskUseCase,
    private val deleteTaskUseCase: DeleteTaskUseCase,
    private val deleteRecurringTaskUseCase: DeleteRecurringTaskUseCase,
) : ViewModel() {

    private val dateFormat = DateTimeFormatter.ofPattern("MMM dd")

    val archivedTasks: StateFlow<List<ArchivedTaskItem>> = taskRepository.observeArchivedOccurrences()
        .map { list ->
            list.map { occ ->
                val outcome = when (occ.preArchiveStatus ?: occ.status) {
                    OccurrenceStatus.COMPLETED_ON_TIME,
                    OccurrenceStatus.COMPLETED_LATE,
                    -> "Completed"
                    OccurrenceStatus.PENDING,
                    OccurrenceStatus.MISSED,
                    -> "Incomplete"
                }
                ArchivedTaskItem(
                    id = occ.id,
                    title = occ.title,
                    originalDateLabel = "Original: ${occ.dueDateLocal.format(dateFormat)}",
                    outcomeLabel = outcome,
                    priority = occ.priority,
                    seriesId = occ.seriesId,
                    isRecurringOccurrence = occ.seriesId != null,
                )
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    fun restoreTask(occurrenceId: String) {
        viewModelScope.launch {
            restoreTaskUseCase(occurrenceId)
        }
    }

    fun deletePermanently(occurrenceId: String) {
        viewModelScope.launch {
            deleteTaskUseCase(occurrenceId)
        }
    }

    fun deleteRecurringPermanently(occurrenceId: String, scope: RecurringDeleteScope) {
        viewModelScope.launch {
            deleteRecurringTaskUseCase(occurrenceId, scope)
        }
    }
}
