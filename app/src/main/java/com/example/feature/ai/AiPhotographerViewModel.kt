package com.example.feature.ai

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.ai.GroqAIService
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AiPhotoAnalysis
import com.example.domain.model.AiResult
import com.example.domain.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class AiCoachStatus {
    data object Idle : AiCoachStatus()
    data object Analyzing : AiCoachStatus()
    data class Ready(val analysis: AiPhotoAnalysis) : AiCoachStatus()
    data class Error(val code: String, val message: String, val retryable: Boolean) : AiCoachStatus()
}

data class AiPhotographerUiState(
    val selectedPhotoUri: String? = null,
    val selectedPhotoLabel: String = "",
    val focusPrompt: String = "",
    val consentGrantedForUpload: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val status: AiCoachStatus = AiCoachStatus.Idle,
    val appliedSettingsMessage: String? = null
)

class AiPhotographerViewModel(
    private val settingsRepository: SettingsRepository,
    private val groqAIService: GroqAIService
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiPhotographerUiState())
    val uiState: StateFlow<AiPhotographerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { s ->
                _uiState.update { it.copy(settings = s) }
            }
        }
    }

    fun setTargetPhoto(uriString: String?, label: String = "") {
        _uiState.update {
            it.copy(
                selectedPhotoUri = uriString,
                selectedPhotoLabel = label.ifBlank { "Selected photo" },
                status = AiCoachStatus.Idle,
                appliedSettingsMessage = null
            )
        }
    }

    fun onFocusPromptChange(text: String) {
        _uiState.update { it.copy(focusPrompt = text.take(240)) }
    }

    fun onConsentChanged(granted: Boolean) {
        _uiState.update { it.copy(consentGrantedForUpload = granted) }
    }

    fun markSettingsApplied(summary: String) {
        _uiState.update { it.copy(appliedSettingsMessage = summary) }
    }

    fun analyzeSelectedPhoto(context: Context) {
        val state = _uiState.value
        val uriStr = state.selectedPhotoUri
        if (uriStr.isNullOrBlank()) {
            _uiState.update {
                it.copy(status = AiCoachStatus.Error("no_photo", "Choose a photo first from your gallery or recent captures.", false))
            }
            return
        }
        val effectiveConsent = !state.settings.aiUploadConsentRequired || state.consentGrantedForUpload
        if (!effectiveConsent) {
            _uiState.update {
                it.copy(status = AiCoachStatus.Error("consent_required", "Confirm upload consent before sending the photo.", false))
            }
            return
        }

        _uiState.update { it.copy(status = AiCoachStatus.Analyzing, appliedSettingsMessage = null) }
        viewModelScope.launch {
            val rawBytes = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(Uri.parse(uriStr))?.use { it.readBytes() }
                }.getOrNull()
            }
            if (rawBytes == null || rawBytes.isEmpty()) {
                _uiState.update {
                    it.copy(status = AiCoachStatus.Error("read_failed", "Unable to read the selected photo from storage.", false))
                }
                return@launch
            }

            when (val res = groqAIService.analyzePhoto(
                rawBaseUrl = state.settings.groqProxyBaseUrl,
                modelId = state.settings.primaryVisionTextModelId,
                rawJpegBytes = rawBytes,
                userFocusPrompt = state.focusPrompt,
                userConsentGranted = true
            )) {
                is AiResult.Success -> _uiState.update {
                    it.copy(status = AiCoachStatus.Ready(res.data))
                }
                is AiResult.Error -> _uiState.update {
                    it.copy(status = AiCoachStatus.Error(res.code, res.safeMessage, res.retryable))
                }
            }
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val groqAIService: GroqAIService
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AiPhotographerViewModel(settingsRepository, groqAIService) as T
        }
    }
}
