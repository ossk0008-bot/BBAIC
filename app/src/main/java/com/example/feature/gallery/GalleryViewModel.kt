package com.example.feature.gallery

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.image.HorizonPostProcessor
import com.example.core.media.DeviceGalleryBridge
import com.example.data.local.MediaItemEntity
import com.example.data.repository.MediaRepository
import com.example.domain.model.GalleryFilter
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class GalleryUiState(
    val filter: GalleryFilter = GalleryFilter.ALL,
    val items: List<MediaItemModel> = emptyList(),
    val selectedItem: MediaItemModel? = null,
    val viewerMessage: String? = null,
    val isSyncingDeviceGallery: Boolean = false
)

class GalleryViewModel(
    private val mediaRepository: MediaRepository
) : ViewModel() {

    private val filterFlow = MutableStateFlow(GalleryFilter.ALL)
    private val selectedItemIdFlow = MutableStateFlow<Long?>(null)
    private val viewerMessageFlow = MutableStateFlow<String?>(null)
    private val isSyncingFlow = MutableStateFlow(false)

    val uiState: StateFlow<GalleryUiState> = combine(
        mediaRepository.allItems,
        filterFlow,
        selectedItemIdFlow,
        viewerMessageFlow,
        isSyncingFlow
    ) { allItems, filter, selectedId, msg, syncing ->
        val filtered = when (filter) {
            GalleryFilter.ALL -> allItems
            GalleryFilter.PHOTOS -> allItems.filter { it.mediaType == MediaType.PHOTO }
            GalleryFilter.LIVE_PHOTOS -> allItems.filter { it.mediaType == MediaType.LIVE_PHOTO }
            GalleryFilter.VIDEOS -> allItems.filter { it.mediaType == MediaType.VIDEO }
            GalleryFilter.FAVORITES -> allItems.filter { it.isFavorite }
        }
        GalleryUiState(
            filter = filter,
            items = filtered,
            selectedItem = allItems.firstOrNull { it.id == selectedId },
            viewerMessage = msg,
            isSyncingDeviceGallery = syncing
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GalleryUiState()
    )

    fun setFilter(filter: GalleryFilter) {
        filterFlow.value = filter
    }

    fun selectItem(item: MediaItemModel?) {
        selectedItemIdFlow.value = item?.id
        viewerMessageFlow.value = null
    }

    fun clearViewerMessage() {
        viewerMessageFlow.value = null
    }

    fun toggleFavorite(item: MediaItemModel) {
        viewModelScope.launch { mediaRepository.toggleFavorite(item) }
    }

    fun deleteItem(item: MediaItemModel) {
        viewModelScope.launch {
            mediaRepository.deleteItem(item)
            if (selectedItemIdFlow.value == item.id) selectedItemIdFlow.value = null
        }
    }

    fun syncWithDeviceGallery() {
        if (isSyncingFlow.value) return
        isSyncingFlow.value = true
        viewModelScope.launch {
            val count = runCatching { mediaRepository.syncFromDeviceGallery() }.getOrDefault(0)
            isSyncingFlow.value = false
            if (count > 0) {
                viewerMessageFlow.value = "Synced $count item(s) from device gallery."
            }
        }
    }

    fun saveLeveledHorizonCopy(
        context: Context,
        item: MediaItemModel,
        rotationDegrees: Float,
        autoCropInscribed: Boolean
    ) {
        viewerMessageFlow.value = "Saving leveled copy…"
        viewModelScope.launch {
            val result = HorizonPostProcessor.saveLeveledCopy(
                context = context,
                sourceUri = Uri.parse(item.uriString),
                rotationDegrees = rotationDegrees,
                autoCropInscribed = autoCropInscribed
            )
            if (result == null) {
                viewerMessageFlow.value = "Unable to save leveled copy."
                return@launch
            }
            val newId = mediaRepository.insertCapturedItem(
                MediaItemEntity(
                    uriString = result.uri.toString(),
                    displayName = result.displayName,
                    mimeType = "image/jpeg",
                    mediaType = MediaType.PHOTO.name,
                    captureFormat = "JPEG LVL",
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
            selectedItemIdFlow.value = newId
            viewerMessageFlow.value = "Saved leveled copy (${result.displayName}); original kept intact."
        }
    }

    fun importExternalPickedMedia(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            for (uri in uris) {
                DeviceGalleryBridge.tryPersistReadPermission(context, uri)
                val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: "image/*"
                val isVideo = mime.startsWith("video/")
                mediaRepository.insertCapturedItem(
                    MediaItemEntity(
                        uriString = uri.toString(),
                        displayName = uri.lastPathSegment?.substringAfterLast('/') ?: if (isVideo) "Picked Video" else "Picked Photo",
                        mimeType = mime,
                        mediaType = if (isVideo) MediaType.VIDEO.name else MediaType.PHOTO.name,
                        captureFormat = "IMPORTED",
                        width = 0,
                        height = 0,
                        durationMs = 0L,
                        sizeBytes = 0L,
                        cameraId = null,
                        iso = null,
                        exposureTimeNs = null,
                        focalLengthMm = null,
                        isFavorite = false,
                        isOwnedByApp = false,
                        createdAtMs = System.currentTimeMillis()
                    )
                )
            }
            viewerMessageFlow.value = "Imported ${uris.size} item(s) from device gallery."
        }
    }

    class Factory(private val mediaRepository: MediaRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GalleryViewModel(mediaRepository) as T
        }
    }
}
