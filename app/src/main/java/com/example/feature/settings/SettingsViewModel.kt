package com.example.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.ai.GroqAIService
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.GridMode
import com.example.domain.model.GroqModelDefaults
import com.example.domain.model.PerformanceProfile
import com.example.domain.model.ProxyHealthResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val draftProxyUrl: String = "",
    val draftPrimaryModel: String = GroqModelDefaults.INITIAL_VISION_AND_TEXT_MODEL,
    val draftOptionalTextModel: String = GroqModelDefaults.OPTIONAL_TEXT_MODEL,
    val draftConsentRequired: Boolean = true,
    val savedBannerVisible: Boolean = false,
    val proxyHealth: ProxyHealthResult = ProxyHealthResult.Idle,
    val draftInitialized: Boolean = false
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val groqAIService: GroqAIService
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { s ->
                _uiState.update { cur ->
                    if (!cur.draftInitialized) {
                        cur.copy(
                            settings = s,
                            draftProxyUrl = s.groqProxyBaseUrl,
                            draftPrimaryModel = s.primaryVisionTextModelId,
                            draftOptionalTextModel = s.optionalTextModelId,
                            draftConsentRequired = s.aiUploadConsentRequired,
                            draftInitialized = true
                        )
                    } else {
                        cur.copy(settings = s)
                    }
                }
            }
        }
    }

    fun setPerformanceProfile(profile: PerformanceProfile) {
        viewModelScope.launch { settingsRepository.updatePerformanceProfile(profile) }
    }

    fun setGridMode(gridMode: GridMode) {
        viewModelScope.launch { settingsRepository.updateGridMode(gridMode) }
    }

    fun setShowHorizonLevel(show: Boolean) {
        viewModelScope.launch { settingsRepository.updateShowHorizonLevel(show) }
    }

    fun setUiOrientationLocked(locked: Boolean) {
        viewModelScope.launch { settingsRepository.updateUiOrientationLocked(locked) }
    }

    fun setVolumeShutterEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.updateVolumeShutterEnabled(enabled) }
    }

    fun onDraftProxyUrlChange(value: String) {
        _uiState.update { it.copy(draftProxyUrl = value, savedBannerVisible = false, proxyHealth = ProxyHealthResult.Idle) }
    }

    fun onDraftPrimaryModelChange(value: String) {
        _uiState.update { it.copy(draftPrimaryModel = value, savedBannerVisible = false) }
    }

    fun onDraftOptionalTextModelChange(value: String) {
        _uiState.update { it.copy(draftOptionalTextModel = value, savedBannerVisible = false) }
    }

    fun onDraftConsentChange(required: Boolean) {
        _uiState.update { it.copy(draftConsentRequired = required, savedBannerVisible = false) }
    }

    fun saveProxyConfig() {
        val state = _uiState.value
        viewModelScope.launch {
            settingsRepository.updateGroqProxyConfig(
                proxyBaseUrl = state.draftProxyUrl,
                primaryModelId = state.draftPrimaryModel,
                optionalTextModelId = state.draftOptionalTextModel,
                consentRequired = state.draftConsentRequired
            )
            _uiState.update { it.copy(savedBannerVisible = true) }
        }
    }

    fun testProxyConnection() {
        val state = _uiState.value
        _uiState.update { it.copy(proxyHealth = ProxyHealthResult.Checking) }
        viewModelScope.launch {
            val result = groqAIService.checkProxyHealth(
                rawBaseUrl = state.draftProxyUrl,
                primaryModelId = state.draftPrimaryModel,
                optionalTextModelId = state.draftOptionalTextModel
            )
            _uiState.update { it.copy(proxyHealth = result) }
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val groqAIService: GroqAIService
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(settingsRepository, groqAIService) as T
        }
    }
}
