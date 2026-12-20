package com.example.feature.editor

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.image.EditorPreset
import com.example.core.image.PhotoEditParams
import com.example.core.image.PhotoEditorEngine
import com.example.data.local.MediaItemEntity
import com.example.data.repository.MediaRepository
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PhotoEditorUiState(
    val sourceItem: MediaItemModel? = null,
    val params: PhotoEditParams = PhotoEditParams(),
    val isSaving: Boolean = false,
    val statusMessage: String? = null,
    val savedCopyId: Long? = null
)

class PhotoEditorViewModel(
    private val mediaRepository: MediaRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PhotoEditorUiState())
    val uiState: StateFlow<PhotoEditorUiState> = _uiState.asStateFlow()

    fun openItem(item: MediaItemModel) {
        val suggestedStraighten = (-(item.capturedRollDegrees ?: 0f)).coerceIn(-15f, 15f)
        _uiState.value = PhotoEditorUiState(
            sourceItem = item,
            params = PhotoEditParams(straightenDegrees = if (kotlin.math.abs(suggestedStraighten) >= 0.4f) suggestedStraighten else 0f)
        )
    }

    fun applyPreset(preset: EditorPreset) {
        _uiState.update {
            it.copy(
                params = it.params.copy(
                    preset = preset,
                    brightness = preset.brightness,
                    contrast = preset.contrast,
                    saturation = preset.saturation,
                    warmth = preset.warmth,
                    vignette = preset.vignette
                ),
                statusMessage = null
            )
        }
    }

    fun updateBrightness(v: Float) = _uiState.update { it.copy(params = it.params.copy(brightness = v), statusMessage = null) }
    fun updateContrast(v: Float) = _uiState.update { it.copy(params = it.params.copy(contrast = v), statusMessage = null) }
    fun updateSaturation(v: Float) = _uiState.update { it.copy(params = it.params.copy(saturation = v), statusMessage = null) }
    fun updateWarmth(v: Float) = _uiState.update { it.copy(params = it.params.copy(warmth = v), statusMessage = null) }
    fun updateVignette(v: Float) = _uiState.update { it.copy(params = it.params.copy(vignette = v), statusMessage = null) }
    fun updateStraighten(v: Float) = _uiState.update { it.copy(params = it.params.copy(straightenDegrees = v), statusMessage = null) }

    fun rotate90() {
        _uiState.update {
            it.copy(params = it.params.copy(quarterTurns = (it.params.quarterTurns + 1) % 4), statusMessage = null)
        }
    }

    fun reset() {
        _uiState.update { it.copy(params = PhotoEditParams(), statusMessage = null) }
    }

    fun saveEditedCopy(context: Context, onSaved: (Long) -> Unit) {
        val item = _uiState.value.sourceItem ?: return
        val params = _uiState.value.params
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, statusMessage = "Saving edited copy…") }
        viewModelScope.launch {
            val result = PhotoEditorEngine.saveEditedCopy(
                context = context,
                sourceUri = Uri.parse(item.uriString),
                params = params
            )
            if (result == null) {
                _uiState.update { it.copy(isSaving = false, statusMessage = "Unable to export edited copy.") }
                return@launch
            }
            val newId = mediaRepository.insertCapturedItem(
                MediaItemEntity(
                    uriString = result.uri.toString(),
                    displayName = result.displayName,
                    mimeType = "image/jpeg",
                    mediaType = MediaType.PHOTO.name,
                    captureFormat = "EDIT",
                    width = result.width,
                    height = result.height,
                    durationMs = 0L,
                    sizeBytes = 0L,
                    cameraId = item.cameraId,
                    iso = item.iso,
                    exposureTimeNs = item.exposureTimeNs,
                    focalLengthMm = item.focalLengthMm,
                    isFavorite = false,
                    isOwnedByApp = true,
                    createdAtMs = System.currentTimeMillis(),
                    capturedRollDegrees = 0f
                )
            )
            _uiState.update {
                it.copy(
                    isSaving = false,
                    savedCopyId = newId,
                    statusMessage = "Saved ${result.displayName} (original untouched)."
                )
            }
            onSaved(newId)
        }
    }

    class Factory(private val mediaRepository: MediaRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PhotoEditorViewModel(mediaRepository) as T
        }
    }
}
