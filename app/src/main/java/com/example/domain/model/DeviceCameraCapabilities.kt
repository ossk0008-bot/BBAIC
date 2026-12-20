package com.example.domain.model

/**
 * Hardware-inspected capabilities queried directly from Camera2 CameraCharacteristics,
 * StreamConfigurationMap, and MediaCodecList.
 * Never infers codec/format support solely from Android API level.
 */
data class ResolutionFpsProfile(
    val width: Int,
    val height: Int,
    val maxFps: Int,
    val isHighSpeed: Boolean = false
) {
    val label: String get() = "${width}×${height} @ ${maxFps}fps"
}

data class VideoEncoderCapability(
    val mimeType: String,
    val displayName: String,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxFrameRate: Int,
    val isHardwareAccelerated: Boolean
)

data class FormatSupportInfo(
    val jpegSupported: Boolean,
    val rawDngSupported: Boolean,
    val heifDecodeApiEligible: Boolean,
    val heifDecodeCodecPresent: Boolean,
    val heifEncodeApiEligible: Boolean,
    val heifEncodeCodecPresent: Boolean
) {
    /** HEIF decoding requires API 28+ AND verified decoder support. */
    val heifDecodeSupported: Boolean get() = heifDecodeApiEligible && heifDecodeCodecPresent

    /** HEIF encoding requires API 29+ AND verified encoder/output support. */
    val heifEncodeSupported: Boolean get() = heifEncodeApiEligible && heifEncodeCodecPresent
}

data class StabilizationInfo(
    val opticalStabilizationSupported: Boolean,
    val videoEisSupported: Boolean,
    val previewStabilizationSupported: Boolean
)

data class HdrCapabilityInfo(
    val tenBitDynamicRangeSupported: Boolean,
    val dynamicRangeProfileLabels: List<String>,
    val camera2HdrSceneModeSupported: Boolean,
    val extensionsStatusNote: String
)

data class CameraModuleCapability(
    val cameraId: String,
    val facing: CameraLensFacing,
    val isLogicalMultiCamera: Boolean,
    val physicalCameraIds: List<String>,
    val sensorOrientationDegrees: Int,
    val focalLengthsMm: List<Float>,
    val maxDigitalZoomRatio: Float,
    val zoomRatioRange: Pair<Float, Float>,
    val hasFlashUnit: Boolean,
    val isoRange: Pair<Int, Int>?,
    val exposureTimeRangeNs: Pair<Long, Long>?,
    val supportsAutoFocus: Boolean,
    val supportsManualFocus: Boolean,
    val supportsManualExposure: Boolean,
    val supportsAeCompensation: Boolean,
    val maxJpegSize: Pair<Int, Int>?,
    val verifiedVideoProfiles: List<ResolutionFpsProfile>,
    val highSpeedVideoProfiles: List<ResolutionFpsProfile>,
    val formatSupport: FormatSupportInfo,
    val stabilization: StabilizationInfo,
    val hdrInfo: HdrCapabilityInfo,
    val videoEncoders: List<VideoEncoderCapability>,
    val hardwareLevelLabel: String
)

data class DeviceCameraCapabilities(
    val apiLevel: Int,
    val cameras: List<CameraModuleCapability>,
    val activeCameraId: String? = null,
    val inspectionNote: String = ""
) {
    val activeCamera: CameraModuleCapability?
        get() = cameras.firstOrNull { it.cameraId == activeCameraId } ?: cameras.firstOrNull()
}
