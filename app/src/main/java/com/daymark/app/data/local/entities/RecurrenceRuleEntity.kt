package com.daymark.app.data.local.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.daymark.app.domain.model.RecurrenceFrequency
import java.time.LocalDate

@Entity(
    tableName = "recurrence_rules",
    foreignKeys = [
        ForeignKey(
            entity = TaskSeriesEntity::class,
            parentColumns = ["id"],
            childColumns = ["seriesId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["seriesId"], unique = true),
        Index(value = ["isEnabled", "startDateLocal", "endDateLocal"]),
    ],
)
data class RecurrenceRuleEntity(
    @PrimaryKey val id: String,
    val seriesId: String,
    val frequency: RecurrenceFrequency,
    val interval: Int,
    val weekdaysMask: Int,
    val dayOfMonth: Int?,
    val isLastDayOfMonth: Boolean,
    val startDateLocal: LocalDate,
    val endDateLocal: LocalDate?,
    val isEnabled: Boolean,
    val generatedThroughDateLocal: LocalDate?,
    val updatedAtEpochMs: Long,
)
