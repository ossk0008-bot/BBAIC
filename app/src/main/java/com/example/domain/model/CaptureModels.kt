package com.example.domain.model

enum class CaptureMode(val label: String) {
    PHOTO("PHOTO"),
    LIVE("LIVE"),
    PRO("PRO"),
    VIDEO("VIDEO")
}

/**
 * Phase 2 still-photo flash modes wired to CameraX ImageCapture.
 * Only exposed when active camera hasFlashUnit() == true.
 */
enum class FlashMode(val label: String) {
    OFF("OFF"),
    AUTO("AUTO"),
    ON("ON");

    fun next(): FlashMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class CaptureTimer(val seconds: Int, val label: String) {
    OFF(0, "Off"),
    THREE(3, "3s"),
    TEN(10, "10s");

    fun next(): CaptureTimer {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class CaptureFormat(val label: String) {
    JPEG("JPEG"),
    RAW("RAW"),
    HEIF("HEIF")
}

enum class WhiteBalancePreset(val label: String, val camera2AwbMode: Int) {
    AUTO("AWB", 1),        // CameraMetadata.CONTROL_AWB_MODE_AUTO
    DAYLIGHT("DAY", 5),    // CONTROL_AWB_MODE_DAYLIGHT
    CLOUDY("CLD", 6),      // CONTROL_AWB_MODE_CLOUDY_DAYLIGHT
    INCANDESCENT("INC", 2),// CONTROL_AWB_MODE_INCANDESCENT
    FLUORESCENT("FLU", 3)  // CONTROL_AWB_MODE_FLUORESCENT
}

enum class VideoQualityOption(val label: String, val estimatedMbps: Int) {
    HD("720p", 12),
    FHD("1080p", 20),
    UHD("4K UHD", 48)
}

enum class VideoFrameRate(val fps: Int, val label: String) {
    FPS_24(24, "24"),
    FPS_30(30, "30"),
    FPS_60(60, "60")
}

data class ManualControlsState(
    val isoAuto: Boolean = true,
    val isoValue: Int = 100,
    val shutterAuto: Boolean = true,
    val shutterTimeNs: Long = 16_666_666L, // ~1/60s
    val focusAuto: Boolean = true,
    val focusDistanceDiopters: Float = 0f,
    val whiteBalance: WhiteBalancePreset = WhiteBalancePreset.AUTO,
    val captureFormat: CaptureFormat = CaptureFormat.JPEG,
    val showHistogram: Boolean = true,
    val showFocusPeaking: Boolean = false
)

data class StorageEstimate(
    val availableBytes: Long = 0L,
    val estimatedMinutesRemaining: Int = 0
)

enum class MediaType {
    PHOTO,
    LIVE_PHOTO,
    VIDEO
}

enum class GalleryFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    LIVE_PHOTOS("Live Photos"),
    VIDEOS("Videos"),
    FAVORITES("Favorites")
}

data class MediaItemModel(
    val id: Long,
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val mediaType: MediaType,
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
)
