package com.daymark.app.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.ReminderLeadTime
import java.time.LocalTime

@Entity(
    tableName = "task_series",
    indices = [
        Index(value = ["rootSeriesId"]),
    ],
)
data class TaskSeriesEntity(
    @PrimaryKey val id: String,
    val rootSeriesId: String,
    val title: String,
    val description: String,
    val priority: EisenhowerPriority,
    val startTimeLocal: LocalTime?,
    val endTimeLocal: LocalTime?,
    val dueTimeLocal: LocalTime?,
    val reminderLeadTime: ReminderLeadTime,
    val isActive: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)
