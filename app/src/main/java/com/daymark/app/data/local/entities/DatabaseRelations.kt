package com.daymark.app.data.local.entities

import androidx.room.Embedded
import androidx.room.Relation

data class TaskSeriesWithRule(
    @Embedded val series: TaskSeriesEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "seriesId",
    )
    val rule: RecurrenceRuleEntity?,
)

data class TaskOccurrenceWithDetails(
    @Embedded val occurrence: TaskOccurrenceEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "occurrenceId",
    )
    val reminder: ReminderEntity?,
    @Relation(
        entity = TaskSeriesEntity::class,
        parentColumn = "seriesId",
        entityColumn = "id",
    )
    val seriesWithRule: TaskSeriesWithRule?,
)

data class ReminderWithOccurrence(
    @Embedded val reminder: ReminderEntity,
    @Relation(
        parentColumn = "occurrenceId",
        entityColumn = "id",
    )
    val occurrence: TaskOccurrenceEntity?,
)
