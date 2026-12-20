package com.example.core.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.util.Size
import com.example.domain.model.CameraLensFacing
import com.example.domain.model.CameraModuleCapability
import com.example.domain.model.DeviceCameraCapabilities
import com.example.domain.model.FormatSupportInfo
import com.example.domain.model.HdrCapabilityInfo
import com.example.domain.model.LensStop
import com.example.domain.model.ResolutionFpsProfile
import com.example.domain.model.StabilizationInfo
import com.example.domain.model.VideoEncoderCapability
import com.example.domain.model.ZoomKind
import kotlin.math.roundToInt

/**
 * Inspects real device camera capabilities from Camera2 CameraCharacteristics,
 * StreamConfigurationMap, and MediaCodecList.
 *
 * Guarantees:
 * - Never infers HEIF/codec support purely from Android API level.
 * - HEIF decode checked as API 28+ AND runtime decoder support.
 * - HEIF encode checked as API 29+ AND runtime encoder / HEIC output support.
 * - JPEG remains supported across minSdk 24+.
 * - Clearly distinguishes optical zoom, digital zoom, and physical camera selection.
 */
class CameraCapabilitiesManager(
    private val context: Context,
    private val apiLevelProvider: () -> Int = { Build.VERSION.SDK_INT }
) {
    fun inspectAll(activeCameraId: String? = null): DeviceCameraCapabilities {
        val apiLevel = apiLevelProvider()
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return DeviceCameraCapabilities(
                apiLevel = apiLevel,
                cameras = emptyList(),
                inspectionNote = "CameraManager system service unavailable on this device."
            )

        val videoEncoders = queryVideoEncoders(apiLevel)
        val heifDecodeCodec = hasHeifCodec(isEncoder = false)
        val heifEncodeCodec = hasHeifCodec(isEncoder = true)

        val cameraIds = runCatching { cameraManager.cameraIdList }.getOrDefault(emptyArray())
        val modules = cameraIds.mapNotNull { id ->
            runCatching {
                inspectSingleCamera(
                    cameraManager = cameraManager,
                    cameraId = id,
                    apiLevel = apiLevel,
                    videoEncoders = videoEncoders,
                    heifDecodeCodecPresent = heifDecodeCodec,
                    heifEncodeCodecPresent = heifEncodeCodec
                )
            }.getOrNull()
        }

        val note = if (modules.isEmpty()) {
            "No accessible Camera2 sensors reported by this device."
        } else {
            "Verified ${modules.size} logical/standalone camera(s) via Camera2 & MediaCodecList (API $apiLevel)."
        }

        return DeviceCameraCapabilities(
            apiLevel = apiLevel,
            cameras = modules,
            activeCameraId = activeCameraId ?: modules.firstOrNull { it.facing == CameraLensFacing.BACK }?.cameraId,
            inspectionNote = note
        )
    }

    /**
     * Derives honest lens/zoom selector stops distinguishing physical camera focal steps
     * from digital crop zoom.
     */
    fun buildLensStops(
        capability: CameraModuleCapability?,
        minZoomRatio: Float,
        maxZoomRatio: Float
    ): List<LensStop> {
        val stops = mutableListOf<LensStop>()
        val baseFocal = capability?.focalLengthsMm?.firstOrNull()

        if (minZoomRatio < 0.9f) {
            stops += LensStop(
                id = "ultrawide",
                label = "${formatZoom(minZoomRatio)}×",
                targetZoomRatio = minZoomRatio,
                focalLengthMm = capability?.focalLengthsMm?.minOrNull(),
                physicalCameraId = capability?.physicalCameraIds?.firstOrNull(),
                kind = if (capability?.isLogicalMultiCamera == true) ZoomKind.PHYSICAL_SWITCH else ZoomKind.OPTICAL
            )
        }

        stops += LensStop(
            id = "primary",
            label = "1×",
            targetZoomRatio = 1f.coerceIn(minZoomRatio, maxZoomRatio),
            focalLengthMm = baseFocal,
            physicalCameraId = null,
            kind = ZoomKind.OPTICAL
        )

        val extraOptical = capability?.focalLengthsMm
            ?.distinct()
            ?.filter { baseFocal != null && baseFocal > 0f && it > baseFocal * 1.4f }
            ?.sorted()
            .orEmpty()

        if (extraOptical.isNotEmpty() && baseFocal != null) {
            extraOptical.take(2).forEachIndexed { idx, focal ->
                val ratio = (focal / baseFocal).coerceIn(minZoomRatio, maxZoomRatio)
                if (ratio > 1.2f) {
                    stops += LensStop(
                        id = "opt_$idx",
                        label = "${formatZoom(ratio)}×",
                        targetZoomRatio = ratio,
                        focalLengthMm = focal,
                        physicalCameraId = capability.physicalCameraIds.getOrNull(idx + 1),
                        kind = if (capability.isLogicalMultiCamera) ZoomKind.PHYSICAL_SWITCH else ZoomKind.OPTICAL
                    )
                }
            }
        } else if (maxZoomRatio >= 2.0f) {
            // Honestly labeled as DIGITAL crop when no separate optical focal length is reported
            stops += LensStop(
                id = "dig_2x",
                label = "2×",
                targetZoomRatio = 2.0f.coerceAtMost(maxZoomRatio),
                focalLengthMm = null,
                physicalCameraId = null,
                kind = ZoomKind.DIGITAL
            )
        }

        return stops.distinctBy { it.label }
    }

    private fun inspectSingleCamera(
        cameraManager: CameraManager,
        cameraId: String,
        apiLevel: Int,
        videoEncoders: List<VideoEncoderCapability>,
        heifDecodeCodecPresent: Boolean,
        heifEncodeCodecPresent: Boolean
    ): CameraModuleCapability {
        val chars = cameraManager.getCameraCharacteristics(cameraId)
        val facingRaw = chars.get(CameraCharacteristics.LENS_FACING)
        val facing = when (facingRaw) {
            CameraCharacteristics.LENS_FACING_FRONT -> CameraLensFacing.FRONT
            else -> CameraLensFacing.BACK
        }

        val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val isLogicalMulti = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && apiLevel >= Build.VERSION_CODES.P) {
            capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
        } else {
            false
        }
        val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && apiLevel >= Build.VERSION_CODES.P && isLogicalMulti) {
            chars.physicalCameraIds.toList().sorted()
        } else {
            emptyList()
        }

        val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList().orEmpty()
        val maxDigitalZoom = (chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f)
            .coerceAtLeast(1f)
        val zoomRatioRange: Pair<Float, Float> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && apiLevel >= Build.VERSION_CODES.R) {
            val range = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (range != null) range.lower to range.upper else 1f to maxDigitalZoom
        } else {
            1f to maxDigitalZoom
        }

        val isoRaw = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRaw = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
        val aeCompRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val supportsManualSensor = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val rawSupported = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)

        val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val jpegSizes = streamMap?.getOutputSizes(ImageFormat.JPEG).orEmpty()
        val maxJpeg = jpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }?.let { it.width to it.height }

        val heicOutputSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            !streamMap?.getOutputSizes(ImageFormat.HEIC).isNullOrEmpty()
        } else {
            false
        }

        val verifiedVideoProfiles = extractVerifiedVideoProfiles(streamMap)
        val highSpeedProfiles = extractHighSpeedProfiles(streamMap)

        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
        val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
        val previewStab = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            eisModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION)
        } else {
            false
        }

        val sceneModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES) ?: IntArray(0)
        val hdrScene = sceneModes.contains(CameraMetadata.CONTROL_SCENE_MODE_HDR)
        val (tenBitHdr, profileLabels) = queryDynamicRangeProfiles(chars, capabilities, apiLevel)

        val hardwareLevelLabel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN"
        }

        return CameraModuleCapability(
            cameraId = cameraId,
            facing = facing,
            isLogicalMultiCamera = isLogicalMulti,
            physicalCameraIds = physicalIds,
            sensorOrientationDegrees = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
            focalLengthsMm = focalLengths,
            maxDigitalZoomRatio = maxDigitalZoom,
            zoomRatioRange = zoomRatioRange,
            hasFlashUnit = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
            isoRange = isoRaw?.let { it.lower to it.upper },
            exposureTimeRangeNs = expRaw?.let { it.lower to it.upper },
            supportsAutoFocus = afModes.any { it != CameraMetadata.CONTROL_AF_MODE_OFF },
            supportsManualFocus = afModes.contains(CameraMetadata.CONTROL_AF_MODE_OFF) &&
                (chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f) > 0f,
            supportsManualExposure = supportsManualSensor && isoRaw != null && expRaw != null,
            supportsAeCompensation = aeCompRange != null && aeCompRange.upper > aeCompRange.lower,
            maxJpegSize = maxJpeg,
            verifiedVideoProfiles = verifiedVideoProfiles,
            highSpeedVideoProfiles = highSpeedProfiles,
            formatSupport = evaluateFormatSupport(
                apiLevel = apiLevel,
                jpegSupported = jpegSizes.isNotEmpty(),
                rawDngSupported = rawSupported,
                heifDecodeCodecPresent = heifDecodeCodecPresent,
                heifEncodeCodecPresent = heifEncodeCodecPresent || heicOutputSupported
            ),
            stabilization = StabilizationInfo(
                opticalStabilizationSupported = oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON),
                videoEisSupported = eisModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON),
                previewStabilizationSupported = previewStab
            ),
            hdrInfo = HdrCapabilityInfo(
                tenBitDynamicRangeSupported = tenBitHdr,
                dynamicRangeProfileLabels = profileLabels,
                camera2HdrSceneModeSupported = hdrScene,
                extensionsStatusNote = "CameraX Extensions checked when camera-extensions is added (Phase 3/4)."
            ),
            videoEncoders = videoEncoders,
            hardwareLevelLabel = hardwareLevelLabel
        )
    }

    private fun extractVerifiedVideoProfiles(streamMap: StreamConfigurationMap?): List<ResolutionFpsProfile> {
        if (streamMap == null) return emptyList()
        val sizes = streamMap.getOutputSizes(android.media.MediaRecorder::class.java) ?: return emptyList()
        val targets = listOf(3840 to 2160, 2560 to 1440, 1920 to 1080, 1280 to 720)
        val profiles = mutableListOf<ResolutionFpsProfile>()

        for ((targetW, targetH) in targets) {
            val match = sizes.firstOrNull {
                (it.width == targetW && it.height == targetH) || (it.width == targetH && it.height == targetW)
            } ?: continue
            val minFrameNs = runCatching {
                streamMap.getOutputMinFrameDuration(android.media.MediaRecorder::class.java, match)
            }.getOrDefault(0L)
            val maxFps = if (minFrameNs > 0L) (1_000_000_000.0 / minFrameNs).roundToInt() else 30
            profiles += ResolutionFpsProfile(
                width = maxOf(match.width, match.height),
                height = minOf(match.width, match.height),
                maxFps = maxFps.coerceAtLeast(1),
                isHighSpeed = false
            )
        }
        return profiles
    }

    private fun extractHighSpeedProfiles(streamMap: StreamConfigurationMap?): List<ResolutionFpsProfile> {
        if (streamMap == null) return emptyList()
        return runCatching {
            streamMap.highSpeedVideoSizes.orEmpty().mapNotNull { size ->
                val maxFps = streamMap.getHighSpeedVideoFpsRangesFor(size)?.maxOfOrNull { it.upper } ?: return@mapNotNull null
                ResolutionFpsProfile(
                    width = maxOf(size.width, size.height),
                    height = minOf(size.width, size.height),
                    maxFps = maxFps,
                    isHighSpeed = true
                )
            }.distinctBy { "${it.width}x${it.height}@${it.maxFps}" }
                .sortedByDescending { it.width * it.height }
        }.getOrDefault(emptyList())
    }

    private fun queryDynamicRangeProfiles(
        chars: CameraCharacteristics,
        capabilities: IntArray,
        apiLevel: Int
    ): Pair<Boolean, List<String>> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || apiLevel < Build.VERSION_CODES.TIRAMISU) {
            return false to emptyList()
        }
        val supportsTenBitCap = capabilities.contains(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT
        )
        val profilesObj = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
        val labels = profilesObj?.supportedProfiles?.mapNotNull { profile ->
            when (profile) {
                DynamicRangeProfiles.HLG10 -> "HLG10"
                DynamicRangeProfiles.HDR10 -> "HDR10"
                DynamicRangeProfiles.HDR10_PLUS -> "HDR10+"
                DynamicRangeProfiles.DOLBY_VISION_10B_HDR_REF -> "Dolby Vision 10b"
                DynamicRangeProfiles.DOLBY_VISION_10B_HDR_OEM -> "Dolby Vision OEM"
                else -> null
            }
        }.orEmpty()
        return supportsTenBitCap to labels
    }

    private fun queryVideoEncoders(apiLevel: Int): List<VideoEncoderCapability> {
        val targetMimes = listOf(
            MediaFormat.MIMETYPE_VIDEO_AVC to "H.264 / AVC",
            MediaFormat.MIMETYPE_VIDEO_HEVC to "H.265 / HEVC",
            "video/av01" to "AV1"
        )
        val codecs = runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos }.getOrDefault(emptyArray())
        val results = mutableListOf<VideoEncoderCapability>()

        for ((mime, label) in targetMimes) {
            val encoder = codecs.firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
            } ?: continue
            val videoCaps = runCatching { encoder.getCapabilitiesForType(mime).videoCapabilities }.getOrNull() ?: continue
            val maxW = videoCaps.supportedWidths.upper
            val maxH = videoCaps.supportedHeights.upper
            val maxFps = runCatching {
                videoCaps.getSupportedFrameRatesFor(
                    minOf(maxW, 1920),
                    minOf(maxH, 1080)
                ).upper.roundToInt()
            }.getOrDefault(30)
            val isHw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && apiLevel >= Build.VERSION_CODES.Q) {
                encoder.isHardwareAccelerated
            } else {
                true
            }
            results += VideoEncoderCapability(
                mimeType = mime,
                displayName = label,
                maxWidth = maxW,
                maxHeight = maxH,
                maxFrameRate = maxFps,
                isHardwareAccelerated = isHw
            )
        }
        return results
    }

    private fun hasHeifCodec(isEncoder: Boolean): Boolean {
        return runCatching {
            val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            codecs.any { info ->
                info.isEncoder == isEncoder && info.supportedTypes.any {
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                        it.equals(MediaFormat.MIMETYPE_IMAGE_ANDROID_HEIC, ignoreCase = true)) ||
                        it.equals("image/heic", ignoreCase = true) ||
                        it.equals("image/heif", ignoreCase = true)
                }
            }
        }.getOrDefault(false)
    }

    companion object {
        /**
         * Pure evaluation function kept testable on the JVM without device HAL access.
         */
        fun evaluateFormatSupport(
            apiLevel: Int,
            jpegSupported: Boolean,
            rawDngSupported: Boolean,
            heifDecodeCodecPresent: Boolean,
            heifEncodeCodecPresent: Boolean
        ): FormatSupportInfo = FormatSupportInfo(
            jpegSupported = jpegSupported,
            rawDngSupported = rawDngSupported,
            heifDecodeApiEligible = apiLevel >= Build.VERSION_CODES.P,
            heifDecodeCodecPresent = heifDecodeCodecPresent,
            heifEncodeApiEligible = apiLevel >= Build.VERSION_CODES.Q,
            heifEncodeCodecPresent = heifEncodeCodecPresent
        )

        fun formatZoom(value: Float): String {
            return if (kotlin.math.abs(value - value.roundToInt()) < 0.08f) {
                value.roundToInt().toString()
            } else {
                String.format(java.util.Locale.US, "%.1f", value)
            }
        }
    }
}
