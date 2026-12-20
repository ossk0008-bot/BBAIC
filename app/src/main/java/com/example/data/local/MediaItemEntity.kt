package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType

@Entity(tableName = "media_items")
data class MediaItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val mediaType: String,
    val captureFormat: String,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val sizeBytes: Long,
    val cameraId: String?,
    val iso: Int?,
    val exposureTimeNs: Long?,
    val focalLengthMm: Float?,
    val isFavorite: Boolean,
    val isOwnedByApp: Boolean,
    val createdAtMs: Long,
    val motionClipUriString: String? = null,
    val capturedRollDegrees: Float? = null
) {
    fun toDomain(): MediaItemModel = MediaItemModel(
        id = id,
        uriString = uriString,
        displayName = displayName,
        mimeType = mimeType,
        mediaType = runCatching { MediaType.valueOf(mediaType) }.getOrDefault(MediaType.PHOTO),
        captureFormat = captureFormat,
        width = width,
        height = height,
        durationMs = durationMs,
        sizeBytes = sizeBytes,
        cameraId = cameraId,
        iso = iso,
        exposureTimeNs = exposureTimeNs,
        focalLengthMm = focalLengthMm,
        isFavorite = isFavorite,
        isOwnedByApp = isOwnedByApp,
        createdAtMs = createdAtMs,
        motionClipUriString = motionClipUriString,
        capturedRollDegrees = capturedRollDegrees
    )
}
