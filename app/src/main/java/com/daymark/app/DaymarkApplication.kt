package com.daymark.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.WorkManager
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.core.notification.NotificationChannels
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.worker.DailyRolloverMaintenanceWorker
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class DaymarkApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: Lazy<HiltWorkerFactory>
    @Inject lateinit var reconcileRemindersUseCase: Lazy<ReconcileRemindersUseCase>
    @Inject lateinit var dispatchers: AppDispatchers

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory.get())
            .build()

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(SupervisorJob() + dispatchers.io).launch {
            NotificationChannels.ensureCreated(this@DaymarkApplication)
            DailyRolloverMaintenanceWorker.scheduleBestEffortPeriodic(
                WorkManager.getInstance(this@DaymarkApplication),
            )
            runCatching { reconcileRemindersUseCase.get().reconcileAllReminders() }
        }
    }
}
