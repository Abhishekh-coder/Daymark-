package com.daymark.app.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.daymark.app.data.local.dao.DailySnapshotDao
import com.daymark.app.data.local.dao.RecurrenceRuleDao
import com.daymark.app.data.local.dao.ReminderDao
import com.daymark.app.data.local.dao.TaskEventDao
import com.daymark.app.data.local.dao.TaskOccurrenceDao
import com.daymark.app.data.local.dao.TaskSeriesDao
import com.daymark.app.data.local.database.DatabaseMigrations
import com.daymark.app.data.local.database.DaymarkDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

private val Context.daymarkPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "daymark_preferences",
)

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDaymarkDatabase(
        @ApplicationContext context: Context,
    ): DaymarkDatabase = Room.databaseBuilder(
        context,
        DaymarkDatabase::class.java,
        DaymarkDatabase.DATABASE_NAME,
    )
        .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
        .build()

    @Provides
    fun provideTaskSeriesDao(database: DaymarkDatabase): TaskSeriesDao = database.taskSeriesDao()

    @Provides
    fun provideRecurrenceRuleDao(database: DaymarkDatabase): RecurrenceRuleDao = database.recurrenceRuleDao()

    @Provides
    fun provideTaskOccurrenceDao(database: DaymarkDatabase): TaskOccurrenceDao = database.taskOccurrenceDao()

    @Provides
    fun provideTaskEventDao(database: DaymarkDatabase): TaskEventDao = database.taskEventDao()

    @Provides
    fun provideReminderDao(database: DaymarkDatabase): ReminderDao = database.reminderDao()

    @Provides
    fun provideDailySnapshotDao(database: DaymarkDatabase): DailySnapshotDao = database.dailySnapshotDao()

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.daymarkPreferencesDataStore
}
