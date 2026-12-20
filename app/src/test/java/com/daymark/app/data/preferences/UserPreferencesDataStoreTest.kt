package com.daymark.app.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalTime

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserPreferencesDataStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `preferences persist across datastore instances and cloud sync defaults to false`() = runBlocking {
        val prefsFile = File(tempFolder.root, "test_daymark.preferences_pb")
        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ds1 = PreferenceDataStoreFactory.create(scope = scope1) { prefsFile }
        val repo1 = PreferencesRepositoryImpl(UserPreferencesDataStore(ds1))

        val defaults = repo1.observePreferences().first()
        assertEquals("", defaults.profileDisplayName)
        assertEquals(ThemeMode.SYSTEM, defaults.themeMode)
        assertTrue(defaults.hapticsEnabled)
        assertFalse(defaults.cloudSyncEnabled)
        assertEquals(6, defaults.dailyTaskTarget)

        repo1.setThemeMode(ThemeMode.MONOCHROME)
        repo1.setHapticsEnabled(false)
        repo1.setDefaultLeadTime(ReminderLeadTime.THIRTY_MINUTES)
        repo1.setDailyOverdueSummaryTime(LocalTime.of(9, 15))
        repo1.updateProfile("Jordan Lee", 10, "content://local/photo.jpg")

        // Cancel and await first DataStore scope before reopening the same file
        scope1.coroutineContext.job.cancelAndJoin()

        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ds2 = PreferenceDataStoreFactory.create(scope = scope2) { prefsFile }
        val repo2 = PreferencesRepositoryImpl(UserPreferencesDataStore(ds2))

        val reloaded = repo2.observePreferences().first()
        assertEquals(ThemeMode.MONOCHROME, reloaded.themeMode)
        assertFalse(reloaded.hapticsEnabled)
        assertEquals(ReminderLeadTime.THIRTY_MINUTES, reloaded.defaultLeadTime)
        assertEquals(LocalTime.of(9, 15), reloaded.dailyOverdueSummaryTimeLocal)
        assertEquals("Jordan Lee", reloaded.profileDisplayName)
        assertEquals(10, reloaded.dailyTaskTarget)
        assertEquals("content://local/photo.jpg", reloaded.profilePhotoUri)
        assertFalse(reloaded.cloudSyncEnabled)

        scope2.coroutineContext.job.cancelAndJoin()
    }
}
