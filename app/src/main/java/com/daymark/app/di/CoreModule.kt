package com.daymark.app.di

import com.daymark.app.BuildConfig
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.core.datetime.SystemDaymarkTimeProvider
import com.daymark.app.core.sync.CloudSyncGateway
import com.daymark.app.core.sync.NoOpCloudSyncGateway
import com.daymark.app.domain.update.InstalledAppVersion
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CoreModule {

    @Provides
    @Singleton
    fun provideAppDispatchers(): AppDispatchers = AppDispatchers()

    @Provides
    @Singleton
    fun provideDaymarkTimeProvider(): DaymarkTimeProvider = SystemDaymarkTimeProvider()

    @Provides
    @Singleton
    fun provideCloudSyncGateway(): CloudSyncGateway = NoOpCloudSyncGateway()

    @Provides
    @Singleton
    fun provideInstalledAppVersion(): InstalledAppVersion = InstalledAppVersion(
        versionCode = BuildConfig.VERSION_CODE,
        versionName = BuildConfig.VERSION_NAME,
        applicationId = BuildConfig.APPLICATION_ID,
    )
}
