package com.daymark.app.presentation.screens.profile

import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.domain.model.UserPreferences
import com.daymark.app.domain.profile.ProfilePhotoResult
import com.daymark.app.domain.profile.ProfilePhotoStorage
import com.daymark.app.domain.repository.ObsoleteAlarmCancelTarget
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.presentation.screens.settings.SettingsViewModel
import java.io.IOException
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PersonalProfileViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var prefsRepo: FakePreferencesRepository
    private lateinit var photoStorage: FakeProfilePhotoStorage

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        prefsRepo = FakePreferencesRepository()
        photoStorage = FakeProfilePhotoStorage()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `selecting and saving promotes photo persists BEFORE deleting previous avatar and syncs with Settings`() = runTest {
        val oldPermanent = "file:///data/user/0/com.daymark.app/files/profile/old.jpg"
        prefsRepo.state.value = UserPreferences(
            profileDisplayName = "Alex",
            dailyTaskTarget = 5,
            profilePhotoUri = oldPermanent,
        )

        val vm = PersonalProfileViewModel(prefsRepo, photoStorage)
        advanceUntilIdle()
        assertTrue(photoStorage.stagingClearedCount >= 1)
        assertEquals(oldPermanent, vm.uiState.value.photoUri)

        // Pick & stage new photo (preview updates immediately; DataStore NOT changed yet)
        vm.onPhotoSelected("content://picker/123")
        advanceUntilIdle()
        val stagedUri = vm.uiState.value.photoUri
        assertNotNull(stagedUri)
        assertTrue(stagedUri!!.contains("profile-staging"))
        assertEquals(oldPermanent, prefsRepo.state.value.profilePhotoUri)

        // Save Profile -> promote -> persist in DataStore -> delete old permanent avatar
        vm.saveProfile()
        advanceUntilIdle()

        val savedPermanent = prefsRepo.state.value.profilePhotoUri
        assertNotNull(savedPermanent)
        assertTrue(savedPermanent!!.contains("/profile/"))
        assertEquals(savedPermanent, vm.uiState.value.photoUri)
        assertEquals("Alex", prefsRepo.state.value.profileDisplayName)
        assertEquals(5, prefsRepo.state.value.dailyTaskTarget)

        // Verify strict ordering: DataStore write occurred BEFORE old file deletion
        val persistIndex = photoStorage.eventLog.indexOf("PERSIST:$savedPermanent")
        val deleteOldIndex = photoStorage.eventLog.indexOf("DELETE:$oldPermanent")
        assertTrue("Expected PERSIST before DELETE, got ${photoStorage.eventLog}", persistIndex in 0 until deleteOldIndex)

        // Settings observes the exact same persisted avatar
        val settingsVm = SettingsViewModel(prefsRepo, photoStorage)
        val job = backgroundScope.launch { settingsVm.uiState.collect {} }
        advanceUntilIdle()
        assertEquals(savedPermanent, settingsVm.uiState.value.profilePhotoUri)
        job.cancel()

        // Simulate app restart with a fresh ViewModel
        val restartedVm = PersonalProfileViewModel(prefsRepo, photoStorage)
        advanceUntilIdle()
        assertEquals(savedPermanent, restartedVm.uiState.value.photoUri)
    }

    @Test
    fun `cancelling picker preserves existing photo and preview`() = runTest {
        val existing = "file:///data/user/0/com.daymark.app/files/profile/existing.jpg"
        prefsRepo.state.value = UserPreferences(profilePhotoUri = existing)

        val vm = PersonalProfileViewModel(prefsRepo, photoStorage)
        advanceUntilIdle()

        vm.onPhotoSelectionCancelled()
        advanceUntilIdle()

        assertEquals(existing, vm.uiState.value.photoUri)
        assertNull(vm.uiState.value.photoErrorMessage)
        assertEquals(existing, prefsRepo.state.value.profilePhotoUri)
    }

    @Test
    fun `navigating away without saving discards staged file and preserves persisted avatar`() = runTest {
        val existing = "file:///data/user/0/com.daymark.app/files/profile/existing.jpg"
        prefsRepo.state.value = UserPreferences(profilePhotoUri = existing)

        val vm = PersonalProfileViewModel(prefsRepo, photoStorage)
        advanceUntilIdle()

        vm.onPhotoSelected("content://picker/unsaved")
        advanceUntilIdle()
        val staged = vm.uiState.value.photoUri!!

        vm.discardStagedChanges()
        advanceUntilIdle()

        assertTrue("Staged file should be deleted", staged in photoStorage.deletedUris)
        assertFalse("Existing permanent file must NOT be deleted", existing in photoStorage.deletedUris)
        assertEquals(existing, prefsRepo.state.value.profilePhotoUri)
    }

    @Test
    fun `failed save rolls back promoted file cleans staging and preserves previous avatar`() = runTest {
        val existing = "file:///data/user/0/com.daymark.app/files/profile/existing.jpg"
        prefsRepo.state.value = UserPreferences(profilePhotoUri = existing)
        prefsRepo.failNextUpdate = true

        val vm = PersonalProfileViewModel(prefsRepo, photoStorage)
        advanceUntilIdle()

        vm.onPhotoSelected("content://picker/fail")
        advanceUntilIdle()
        val staged = vm.uiState.value.photoUri!!

        vm.saveProfile()
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.photoErrorMessage)
        assertFalse(vm.uiState.value.isSaving)
        assertEquals(existing, prefsRepo.state.value.profilePhotoUri)
        assertFalse("Old avatar must NOT be deleted on failed save", existing in photoStorage.deletedUris)
        assertTrue("Staged file should be cleaned up", staged in photoStorage.deletedUris)
        assertTrue("Promoted file should be rolled back", photoStorage.lastPromotedUri in photoStorage.deletedUris)
    }

    @Test
    fun `invalid or corrupted image surfaces error without clearing existing photo`() = runTest {
        val existing = "file:///data/user/0/com.daymark.app/files/profile/existing.jpg"
        prefsRepo.state.value = UserPreferences(profilePhotoUri = existing)
        photoStorage.nextStageError = "This file is not a valid or supported image."

        val vm = PersonalProfileViewModel(prefsRepo, photoStorage)
        advanceUntilIdle()

        vm.onPhotoSelected("content://picker/corrupt")
        advanceUntilIdle()

        assertEquals(existing, vm.uiState.value.photoUri)
        assertEquals("This file is not a valid or supported image.", vm.uiState.value.photoErrorMessage)
        assertFalse(vm.uiState.value.isProcessingPhoto)
    }

    @Test
    fun `removing photo persists null BEFORE deleting permanent avatar`() = runTest {
        val existing = "file:///data/user/0/com.daymark.app/files/profile/existing.jpg"
        prefsRepo.state.value = UserPreferences(profilePhotoUri = existing)

        val vm = PersonalProfileViewModel(prefsRepo, photoStorage)
        advanceUntilIdle()

        vm.removePhoto()
        assertNull(vm.uiState.value.photoUri)
        assertFalse("Must not delete permanent file before Save", existing in photoStorage.deletedUris)

        vm.saveProfile()
        advanceUntilIdle()

        assertNull(prefsRepo.state.value.profilePhotoUri)
        val persistNullIdx = photoStorage.eventLog.indexOf("PERSIST:null")
        val deleteOldIdx = photoStorage.eventLog.indexOf("DELETE:$existing")
        assertTrue("Expected PERSIST:null before DELETE, got ${photoStorage.eventLog}", persistNullIdx in 0 until deleteOldIdx)
    }

    private inner class FakePreferencesRepository : PreferencesRepository {
        val state = MutableStateFlow(UserPreferences())
        var failNextUpdate = false

        override fun observePreferences(): Flow<UserPreferences> = state
        override suspend fun setThemeMode(mode: ThemeMode) {}
        override suspend fun setHapticsEnabled(enabled: Boolean) {}
        override suspend fun setNotificationsEnabled(enabled: Boolean) {}
        override suspend fun setDefaultLeadTime(leadTime: ReminderLeadTime) {}
        override suspend fun setDailyOverdueSummaryTime(time: LocalTime) {}
        override suspend fun setSoundAndVibrationEnabled(enabled: Boolean) {}
        override suspend fun setQuickCompleteActionEnabled(enabled: Boolean) {}
        override suspend fun setCloudSyncEnabled(enabled: Boolean) {}
        override suspend fun updateProfile(displayName: String, dailyTaskTarget: Int, photoUri: String?) {
            if (failNextUpdate) {
                failNextUpdate = false
                throw IOException("Simulated DataStore write failure")
            }
            photoStorage.eventLog.add("PERSIST:$photoUri")
            state.value = state.value.copy(
                profileDisplayName = displayName,
                dailyTaskTarget = dailyTaskTarget,
                profilePhotoUri = photoUri,
            )
        }
        override suspend fun replacePreferences(preferences: UserPreferences) {
            state.value = preferences
        }
        override suspend fun getPendingObsoleteAlarmCancels(): List<ObsoleteAlarmCancelTarget> = emptyList()
        override suspend fun enqueuePendingObsoleteAlarmCancels(targets: List<ObsoleteAlarmCancelTarget>) {}
        override suspend fun removePendingObsoleteAlarmCancels(targets: List<ObsoleteAlarmCancelTarget>) {}
    }

    private class FakeProfilePhotoStorage : ProfilePhotoStorage {
        var nextStageError: String? = null
        var stagingClearedCount = 0
        var lastPromotedUri: String? = null
        val deletedUris = mutableSetOf<String>()
        val eventLog = mutableListOf<String>()
        private var counter = 0

        override suspend fun stagePickedPhoto(sourceUriString: String): ProfilePhotoResult {
            nextStageError?.let { return ProfilePhotoResult.Error(it) }
            counter++
            return ProfilePhotoResult.Success("file:///data/user/0/com.daymark.app/cache/profile-staging/staged_$counter.jpg")
        }

        override suspend fun promoteStagedToPermanent(stagedUriString: String): ProfilePhotoResult {
            counter++
            val promoted = "file:///data/user/0/com.daymark.app/files/profile/avatar_$counter.jpg"
            lastPromotedUri = promoted
            eventLog.add("PROMOTE:$promoted")
            return ProfilePhotoResult.Success(promoted)
        }

        override suspend fun deleteFileIfOwned(uriString: String?) {
            if (uriString != null) {
                deletedUris.add(uriString)
                eventLog.add("DELETE:$uriString")
            }
        }

        override suspend fun clearStagingDirectory() {
            stagingClearedCount++
            eventLog.add("CLEAR_STAGING")
        }

        override suspend fun decodeAvatarBitmap(uriString: String?): Any? = null
    }
}
