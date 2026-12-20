package com.daymark.app.worker

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.InputStreamReader

@RunWith(AndroidJUnit4::class)
class DailyRolloverMaintenanceWorkerDeviceTest {

    @Test
    fun daymarkApplicationEnqueuesUniquePeriodicWorkerOnceWithKeepAndRegistersSystemJob() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val workManager = WorkManager.getInstance(context)

        // Wait briefly for DaymarkApplication's background IO startup coroutine to enqueue unique work.
        var infosBefore = workManager
            .getWorkInfosForUniqueWork(DailyRolloverMaintenanceWorker.UNIQUE_WORK_NAME)
            .get()
        var attempts = 0
        while (infosBefore.isEmpty() && attempts < 40) {
            Thread.sleep(50)
            infosBefore = workManager
                .getWorkInfosForUniqueWork(DailyRolloverMaintenanceWorker.UNIQUE_WORK_NAME)
                .get()
            attempts++
        }
        assertEquals(1, infosBefore.size)
        assertEquals(WorkInfo.State.ENQUEUED, infosBefore.first().state)
        val initialId = infosBefore.first().id

        // Re-scheduling simulates subsequent application launches under ExistingPeriodicWorkPolicy.KEEP
        DailyRolloverMaintenanceWorker.scheduleBestEffortPeriodic(workManager)
        val infosAfter = workManager
            .getWorkInfosForUniqueWork(DailyRolloverMaintenanceWorker.UNIQUE_WORK_NAME)
            .get()
        assertEquals(1, infosAfter.size)
        assertEquals(initialId, infosAfter.first().id)

        // Confirm OS JobScheduler persisted WorkManager's SystemJobService job for com.daymark.app
        val jobDump = runShell("dumpsys jobscheduler")
        assertTrue(
            "Expected persistent WorkManager SystemJobService job for com.daymark.app in dumpsys jobscheduler",
            jobDump.contains("com.daymark.app/androidx.work.impl.background.systemjob.SystemJobService"),
        )
    }

    private fun runShell(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
            BufferedReader(InputStreamReader(input)).use { reader ->
                return reader.readText()
            }
        }
    }
}
