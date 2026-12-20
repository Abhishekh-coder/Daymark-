package com.daymark.app.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDate

@Entity(tableName = "daily_snapshots")
data class DailySnapshotEntity(
    @PrimaryKey val dateLocal: LocalDate,
    val scheduledCount: Int,
    val completedOnTimeCount: Int,
    val completedLateCount: Int,
    val missedCount: Int,
    val rescheduledCount: Int,
    val pendingEndOfDayCount: Int,
    val completionRatePercent: Float,
    val computedAtEpochMs: Long,
)
