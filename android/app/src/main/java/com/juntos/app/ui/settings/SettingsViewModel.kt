package com.juntos.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.juntos.app.data.JuntosRepository
import com.juntos.app.data.SettingsStore
import com.juntos.app.data.UserSettings
import com.juntos.app.push.FcmRegistrar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: UserSettings = UserSettings(),
    val isSaving: Boolean = false,
    val message: String? = null,
)

class SettingsViewModel(
    private val repository: JuntosRepository,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsStore.settingsFlow.collect { s ->
                _uiState.update { it.copy(settings = s) }
            }
        }
    }

    fun setLocationPaused(paused: Boolean) {
        viewModelScope.launch {
            settingsStore.setLocationPaused(paused)
        }
    }

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setDarkMode(enabled)
        }
    }

    fun saveConnection(url: String, token: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, message = null) }
            try {
                val me = repository.testAndSaveConnection(url, token)
                FcmRegistrar.syncTokenIfAvailable(repository)
                _uiState.update { it.copy(isSaving = false, message = "Conectado como ${me.name}") }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isSaving = false, message = e.message ?: "Error de conexión")
                }
            }
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            try {
                repository.logout()
            } finally {
                onLoggedOut()
            }
        }
    }

    fun createManualEncounter(onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            try {
                val id = repository.createManualEncounter()
                onCreated(id)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(message = e.message ?: "No se pudo crear el encuentro")
                }
            }
        }
    }

    class Factory(
        private val repository: JuntosRepository,
        private val settingsStore: SettingsStore,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(repository, settingsStore) as T
        }
    }
}
