package com.daymark.app.di

import com.daymark.app.core.haptics.AndroidHapticController
import com.daymark.app.core.notification.AndroidReminderPlatformScheduler
import com.daymark.app.core.notification.AndroidTaskNotificationPresenter
import com.daymark.app.data.backup.AndroidSafDocumentStorage
import com.daymark.app.data.backup.SafDocumentStorage
import com.daymark.app.domain.notification.HapticController
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.notification.TaskNotificationPresenter
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PlatformModule {

    @Binds
    @Singleton
    abstract fun bindReminderPlatformScheduler(
        impl: AndroidReminderPlatformScheduler,
    ): ReminderPlatformScheduler

    @Binds
    @Singleton
    abstract fun bindTaskNotificationPresenter(
        impl: AndroidTaskNotificationPresenter,
    ): TaskNotificationPresenter

    @Binds
    @Singleton
    abstract fun bindHapticController(
        impl: AndroidHapticController,
    ): HapticController

    @Binds
    @Singleton
    abstract fun bindSafDocumentStorage(
        impl: AndroidSafDocumentStorage,
    ): SafDocumentStorage
}
