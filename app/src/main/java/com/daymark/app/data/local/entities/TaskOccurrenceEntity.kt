package com.daymark.app.data.local.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import java.time.LocalDate
import java.time.LocalTime

@Entity(
    tableName = "task_occurrences",
    foreignKeys = [
        ForeignKey(
            entity = TaskSeriesEntity::class,
            parentColumns = ["id"],
            childColumns = ["seriesId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["seriesId", "occurrenceDateLocal"], unique = true),
        Index(value = ["rootSeriesId", "occurrenceDateLocal"], unique = true),
        Index(value = ["dueDateLocal", "isArchived", "status"]),
        Index(value = ["isArchived", "status"]),
    ],
)
data class TaskOccurrenceEntity(
    @PrimaryKey val id: String,
    val seriesId: String?,
    val rootSeriesId: String?,
    val occurrenceDateLocal: LocalDate?,
    val title: String,
    val description: String,
    val priority: EisenhowerPriority,
    val dueDateLocal: LocalDate,
    val startTimeLocal: LocalTime?,
    val endTimeLocal: LocalTime?,
    val dueTimeLocal: LocalTime?,
    val status: OccurrenceStatus,
    val isArchived: Boolean,
    val archivedAtEpochMs: Long?,
    val preArchiveStatus: OccurrenceStatus?,
    val isDetachedFromSeries: Boolean,
    val wasEverOverdue: Boolean,
    val completedAtEpochMs: Long?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)
