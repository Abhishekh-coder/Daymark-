package com.daymark.app.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Best-effort daily analytics safety-net worker for Phase 7 strict tracking.
 *
 * Strictly scoped to missed-deadline rollover ([OccurrenceStatus.MISSED] + [TaskEventType.MARKED_MISSED])
 * and [com.daymark.app.domain.model.DailySnapshot] materialization. Never generates recurring task
 * occurrences or executes exact-time notifications.
 */
@HiltWorker
class DailyRolloverMaintenanceWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result =
        runCatching {
            reconcileStrictTrackingUseCase()
            Result.success()
        }.getOrElse {
            Result.retry()
        }

    companion object {
        const val UNIQUE_WORK_NAME = "daymark_daily_rollover_maintenance"

        fun scheduleBestEffortPeriodic(workManager: WorkManager) {
            val request = PeriodicWorkRequestBuilder<DailyRolloverMaintenanceWorker>(
                repeatInterval = 24L,
                repeatIntervalTimeUnit = TimeUnit.HOURS,
            ).build()
            workManager.enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
