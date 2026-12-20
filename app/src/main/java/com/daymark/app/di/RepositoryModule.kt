package com.daymark.app.di

import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.BackupRepositoryImpl
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.data.repository.RecurrenceRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.data.update.UpdateRepositoryImpl
import com.daymark.app.domain.repository.AnalyticsRepository
import com.daymark.app.domain.repository.BackupRepository
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.repository.RecurrenceRepository
import com.daymark.app.domain.repository.ReminderRepository
import com.daymark.app.domain.repository.TaskRepository
import com.daymark.app.domain.update.UpdateRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindTaskRepository(impl: TaskRepositoryImpl): TaskRepository

    @Binds
    @Singleton
    abstract fun bindRecurrenceRepository(impl: RecurrenceRepositoryImpl): RecurrenceRepository

    @Binds
    @Singleton
    abstract fun bindAnalyticsRepository(impl: AnalyticsRepositoryImpl): AnalyticsRepository

    @Binds
    @Singleton
    abstract fun bindReminderRepository(impl: ReminderRepositoryImpl): ReminderRepository

    @Binds
    @Singleton
    abstract fun bindPreferencesRepository(impl: PreferencesRepositoryImpl): PreferencesRepository

    @Binds
    @Singleton
    abstract fun bindBackupRepository(impl: BackupRepositoryImpl): BackupRepository

    @Binds
    @Singleton
    abstract fun bindUpdateRepository(impl: UpdateRepositoryImpl): UpdateRepository
}
