package com.daymark.app.data.local.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState

@Entity(
    tableName = "reminders",
    foreignKeys = [
        ForeignKey(
            entity = TaskOccurrenceEntity::class,
            parentColumns = ["id"],
            childColumns = ["occurrenceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["occurrenceId"], unique = true),
        Index(value = ["scheduleState", "scheduledTriggerEpochMs"]),
    ],
)
data class ReminderEntity(
    @PrimaryKey val id: String,
    val occurrenceId: String,
    val leadTimeType: ReminderLeadTime,
    val isEnabled: Boolean,
    val scheduledTriggerEpochMs: Long?,
    val alarmRequestCode: Int,
    val scheduleState: ReminderScheduleState,
    val updatedAtEpochMs: Long,
)
