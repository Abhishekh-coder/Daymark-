package com.daymark.app.presentation.screens.profile

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.domain.profile.ProfilePhotoResult
import com.daymark.app.domain.profile.ProfilePhotoStorage
import com.daymark.app.domain.repository.PreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PersonalProfileUiState(
    val displayName: String = "",
    val dailyTaskTargetText: String = "6",
    val photoUri: String? = null,
    val isProcessingPhoto: Boolean = false,
    val isSaving: Boolean = false,
    val photoErrorMessage: String? = null,
    val isLoaded: Boolean = false,
    val savedEventToken: Long = 0L,
)

@HiltViewModel
class PersonalProfileViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val profilePhotoStorage: ProfilePhotoStorage,
) : ViewModel() {

    private var hasUserEdited = false
    private var hasSavedCurrentStage = false
    private var persistedPhotoUri: String? = null
    private var stagedPhotoUri: String? = null

    private val _uiState = MutableStateFlow(PersonalProfileUiState())
    val uiState: StateFlow<PersonalProfileUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            profilePhotoStorage.clearStagingDirectory()
            val prefs = preferencesRepository.observePreferences().first()
            persistedPhotoUri = prefs.profilePhotoUri
            _uiState.update { state ->
                if (hasUserEdited) {
                    state.copy(isLoaded = true)
                } else {
                    state.copy(
                        displayName = prefs.profileDisplayName,
                        dailyTaskTargetText = prefs.dailyTaskTarget.toString(),
                        photoUri = prefs.profilePhotoUri,
                        isLoaded = true,
                    )
                }
            }
        }
    }

    fun updateDisplayName(name: String) {
        hasUserEdited = true
        _uiState.update { it.copy(displayName = name) }
    }

    fun updateDailyTarget(raw: String) {
        hasUserEdited = true
        _uiState.update { it.copy(dailyTaskTargetText = raw.filter { ch -> ch.isDigit() }) }
    }

    fun onPhotoSelected(sourceUriString: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessingPhoto = true, photoErrorMessage = null) }
            when (val result = profilePhotoStorage.stagePickedPhoto(sourceUriString)) {
                is ProfilePhotoResult.Success -> {
                    val previousStaged = stagedPhotoUri
                    stagedPhotoUri = result.uriString
                    hasSavedCurrentStage = false
                    hasUserEdited = true
                    _uiState.update {
                        it.copy(
                            photoUri = result.uriString,
                            isProcessingPhoto = false,
                            photoErrorMessage = null,
                        )
                    }
                    if (previousStaged != null && previousStaged != result.uriString) {
                        profilePhotoStorage.deleteFileIfOwned(previousStaged)
                    }
                }

                is ProfilePhotoResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isProcessingPhoto = false,
                            photoErrorMessage = result.message,
                        )
                    }
                }
            }
        }
    }

    fun onPhotoSelectionCancelled() {
        _uiState.update { it.copy(photoErrorMessage = null) }
    }

    fun removePhoto() {
        val previousStaged = stagedPhotoUri
        stagedPhotoUri = null
        hasSavedCurrentStage = false
        hasUserEdited = true
        _uiState.update { it.copy(photoUri = null, photoErrorMessage = null) }
        if (previousStaged != null) {
            viewModelScope.launch {
                profilePhotoStorage.deleteFileIfOwned(previousStaged)
            }
        }
    }

    fun clearPhotoError() {
        _uiState.update { it.copy(photoErrorMessage = null) }
    }

    suspend fun decodeAvatarBitmap(uriString: String?): Bitmap? =
        profilePhotoStorage.decodeAvatarBitmap(uriString) as? Bitmap

    fun discardStagedChanges() {
        val toDelete = stagedPhotoUri
        stagedPhotoUri = null
        if (toDelete != null && !hasSavedCurrentStage) {
            viewModelScope.launch {
                profilePhotoStorage.deleteFileIfOwned(toDelete)
            }
        }
    }

    fun saveProfile() {
        val current = _uiState.value
        if (current.isSaving || current.isProcessingPhoto) return
        val target = (current.dailyTaskTargetText.toIntOrNull() ?: 6).coerceIn(1, 30)
        val previousPermanent = persistedPhotoUri
        val currentStaged = stagedPhotoUri

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, photoErrorMessage = null) }

            var promotedPermanentUri: String? = null
            val uriToPersist: String? = if (currentStaged != null) {
                when (val promoted = profilePhotoStorage.promoteStagedToPermanent(currentStaged)) {
                    is ProfilePhotoResult.Success -> {
                        promotedPermanentUri = promoted.uriString
                        promoted.uriString
                    }

                    is ProfilePhotoResult.Error -> {
                        profilePhotoStorage.deleteFileIfOwned(currentStaged)
                        stagedPhotoUri = null
                        _uiState.update {
                            it.copy(
                                isSaving = false,
                                photoUri = previousPermanent,
                                photoErrorMessage = promoted.message,
                            )
                        }
                        return@launch
                    }
                }
            } else {
                current.photoUri
            }

            try {
                // Persist new permanent URI in DataStore BEFORE deleting the old avatar.
                preferencesRepository.updateProfile(
                    displayName = current.displayName,
                    dailyTaskTarget = target,
                    photoUri = uriToPersist,
                )
            } catch (e: CancellationException) {
                if (promotedPermanentUri != null) {
                    profilePhotoStorage.deleteFileIfOwned(promotedPermanentUri)
                }
                throw e
            } catch (_: Throwable) {
                if (promotedPermanentUri != null) {
                    profilePhotoStorage.deleteFileIfOwned(promotedPermanentUri)
                }
                if (currentStaged != null) {
                    profilePhotoStorage.deleteFileIfOwned(currentStaged)
                    stagedPhotoUri = null
                }
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        photoErrorMessage = "Failed to save profile changes. Please try again.",
                    )
                }
                return@launch
            }

            persistedPhotoUri = uriToPersist
            stagedPhotoUri = null
            hasSavedCurrentStage = true

            // Only delete previous permanent avatar AFTER DataStore write succeeded.
            if (previousPermanent != null && previousPermanent != uriToPersist) {
                profilePhotoStorage.deleteFileIfOwned(previousPermanent)
            }

            _uiState.update {
                it.copy(
                    photoUri = uriToPersist,
                    dailyTaskTargetText = target.toString(),
                    isSaving = false,
                    savedEventToken = it.savedEventToken + 1L,
                )
            }
        }
    }

    override fun onCleared() {
        val abandonedStage = stagedPhotoUri
        if (abandonedStage != null && !hasSavedCurrentStage) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                profilePhotoStorage.deleteFileIfOwned(abandonedStage)
            }
        }
        super.onCleared()
    }
}
