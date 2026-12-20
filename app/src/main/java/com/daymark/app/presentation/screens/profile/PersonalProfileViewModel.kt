package com.daymark.app.presentation.screens.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.domain.repository.PreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PersonalProfileUiState(
    val displayName: String = "",
    val dailyTaskTargetText: String = "6",
    val photoUri: String? = null,
    val isLoaded: Boolean = false,
    val savedEventToken: Long = 0L,
)

@HiltViewModel
class PersonalProfileViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private var hasUserEdited = false
    private val _uiState = MutableStateFlow(PersonalProfileUiState())
    val uiState: StateFlow<PersonalProfileUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val prefs = preferencesRepository.observePreferences().first()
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

    fun saveProfile() {
        val current = _uiState.value
        val target = (current.dailyTaskTargetText.toIntOrNull() ?: 6).coerceIn(1, 30)
        viewModelScope.launch {
            preferencesRepository.updateProfile(
                displayName = current.displayName,
                dailyTaskTarget = target,
                photoUri = current.photoUri,
            )
            _uiState.update {
                it.copy(
                    dailyTaskTargetText = target.toString(),
                    savedEventToken = it.savedEventToken + 1L,
                )
            }
        }
    }
}
