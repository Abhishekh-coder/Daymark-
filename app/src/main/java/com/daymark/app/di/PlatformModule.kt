package com.daymark.app.di

import com.daymark.app.core.haptics.AndroidHapticController
import com.daymark.app.core.notification.AndroidReminderPlatformScheduler
import com.daymark.app.core.notification.AndroidTaskNotificationPresenter
import com.daymark.app.core.profile.AndroidProfilePhotoStorage
import com.daymark.app.core.update.AndroidApkInstaller
import com.daymark.app.data.backup.AndroidSafDocumentStorage
import com.daymark.app.data.backup.SafDocumentStorage
import com.daymark.app.data.update.GitHubUpdateApiClient
import com.daymark.app.data.update.UpdateHttpClient
import com.daymark.app.domain.notification.HapticController
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.notification.TaskNotificationPresenter
import com.daymark.app.domain.profile.ProfilePhotoStorage
import com.daymark.app.domain.update.ApkInstaller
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

    @Binds
    @Singleton
    abstract fun bindApkInstaller(
        impl: AndroidApkInstaller,
    ): ApkInstaller

    @Binds
    @Singleton
    abstract fun bindUpdateHttpClient(
        impl: GitHubUpdateApiClient,
    ): UpdateHttpClient

    @Binds
    @Singleton
    abstract fun bindProfilePhotoStorage(
        impl: AndroidProfilePhotoStorage,
    ): ProfilePhotoStorage
}
