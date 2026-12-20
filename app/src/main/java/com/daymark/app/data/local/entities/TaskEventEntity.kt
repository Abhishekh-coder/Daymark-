package com.daymark.app.data.local.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.daymark.app.domain.model.TaskEventType
import java.time.LocalDate

@Entity(
    tableName = "task_events",
    foreignKeys = [
        ForeignKey(
            entity = TaskOccurrenceEntity::class,
            parentColumns = ["id"],
            childColumns = ["occurrenceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["occurrenceId", "occurredAtEpochMs"]),
        Index(value = ["localDateKey", "eventType"]),
    ],
)
data class TaskEventEntity(
    @PrimaryKey val id: String,
    val occurrenceId: String,
    val seriesId: String?,
    val eventType: TaskEventType,
    val previousStateJson: String?,
    val newStateJson: String?,
    val localDateKey: LocalDate,
    val occurredAtEpochMs: Long,
)
