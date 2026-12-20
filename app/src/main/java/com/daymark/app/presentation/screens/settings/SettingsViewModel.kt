package com.daymark.app.presentation.screens.settings

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.domain.profile.ProfilePhotoStorage
import com.daymark.app.domain.repository.PreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val profileDisplayName: String = "",
    val profileInitials: String = "DM",
    val profilePhotoUri: String? = null,
    val hapticsEnabled: Boolean = true,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val profilePhotoStorage: ProfilePhotoStorage,
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = preferencesRepository.observePreferences()
        .map { prefs ->
            val initials = prefs.profileDisplayName
                .split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercaseChar().toString() }
                .ifBlank { "DM" }
            SettingsUiState(
                profileDisplayName = prefs.profileDisplayName,
                profileInitials = initials,
                profilePhotoUri = prefs.profilePhotoUri,
                hapticsEnabled = prefs.hapticsEnabled,
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SettingsUiState(),
        )

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setHapticsEnabled(enabled)
        }
    }

    suspend fun decodeAvatarBitmap(uriString: String?): Bitmap? =
        profilePhotoStorage.decodeAvatarBitmap(uriString) as? Bitmap
}
