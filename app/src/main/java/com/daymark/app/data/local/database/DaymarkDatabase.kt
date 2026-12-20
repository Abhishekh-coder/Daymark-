package com.daymark.app.data.local.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.daymark.app.data.local.converters.DaymarkTypeConverters
import com.daymark.app.data.local.dao.DailySnapshotDao
import com.daymark.app.data.local.dao.RecurrenceRuleDao
import com.daymark.app.data.local.dao.ReminderDao
import com.daymark.app.data.local.dao.TaskEventDao
import com.daymark.app.data.local.dao.TaskOccurrenceDao
import com.daymark.app.data.local.dao.TaskSeriesDao
import com.daymark.app.data.local.entities.DailySnapshotEntity
import com.daymark.app.data.local.entities.RecurrenceRuleEntity
import com.daymark.app.data.local.entities.ReminderEntity
import com.daymark.app.data.local.entities.TaskEventEntity
import com.daymark.app.data.local.entities.TaskOccurrenceEntity
import com.daymark.app.data.local.entities.TaskSeriesEntity

@Database(
    entities = [
        TaskSeriesEntity::class,
        RecurrenceRuleEntity::class,
        TaskOccurrenceEntity::class,
        TaskEventEntity::class,
        ReminderEntity::class,
        DailySnapshotEntity::class,
    ],
    version = DaymarkDatabase.DATABASE_VERSION,
    exportSchema = true,
)
@TypeConverters(DaymarkTypeConverters::class)
abstract class DaymarkDatabase : RoomDatabase() {
    abstract fun taskSeriesDao(): TaskSeriesDao
    abstract fun recurrenceRuleDao(): RecurrenceRuleDao
    abstract fun taskOccurrenceDao(): TaskOccurrenceDao
    abstract fun taskEventDao(): TaskEventDao
    abstract fun reminderDao(): ReminderDao
    abstract fun dailySnapshotDao(): DailySnapshotDao

    companion object {
        const val DATABASE_NAME = "daymark.db"
        const val DATABASE_VERSION = 2
    }
}
