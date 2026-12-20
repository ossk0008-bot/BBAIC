package com.example.domain.model

enum class CameraLensFacing {
    BACK,
    FRONT
}

enum class GridMode(val label: String) {
    OFF("Off"),
    RULE_OF_THIRDS("3×3"),
    GOLDEN_RATIO("Phi"),
    CROSSHAIR("Cross");

    fun next(): GridMode {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }
}

/**
 * Phase 1 flash/lighting state.
 * Note: AUTO / ON / OFF still-photo flash modes require ImageCapture and are deferred to Phase 2.
 */
enum class TorchState {
    UNAVAILABLE,
    OFF,
    ON
}

/**
 * Strictly distinguishes the three zoom/lens selection mechanisms on Android cameras.
 */
enum class ZoomKind {
    OPTICAL,
    DIGITAL,
    PHYSICAL_SWITCH
}

data class LensStop(
    val id: String,
    val label: String,
    val targetZoomRatio: Float,
    val focalLengthMm: Float?,
    val physicalCameraId: String?,
    val kind: ZoomKind
)

data class ZoomStateInfo(
    val currentRatio: Float = 1f,
    val minRatio: Float = 1f,
    val maxRatio: Float = 1f,
    val linearZoom: Float = 0f,
    val activeKind: ZoomKind = ZoomKind.OPTICAL,
    val activePhysicalCameraId: String? = null
) {
    companion object {
        /**
         * Classifies whether a requested zoom ratio is optical (matching a true focal step or <= 1.02x
         * on single-lens sensors) or digital crop scaling.
         */
        fun classifyZoom(
            ratio: Float,
            opticalStops: List<Float>,
            isPhysicalCameraSelected: Boolean
        ): ZoomKind {
            if (isPhysicalCameraSelected) return ZoomKind.PHYSICAL_SWITCH
            val isOpticalMatch = opticalStops.any { kotlin.math.abs(it - ratio) <= 0.04f }
            return if (isOpticalMatch || (opticalStops.isEmpty() && kotlin.math.abs(ratio - 1f) <= 0.02f)) {
                ZoomKind.OPTICAL
            } else {
                ZoomKind.DIGITAL
            }
        }
    }
}

data class ExposureInfo(
    val index: Int = 0,
    val minIndex: Int = 0,
    val maxIndex: Int = 0,
    val stepEv: Float = 0f
) {
    val isSupported: Boolean get() = maxIndex > minIndex && stepEv > 0f
    val currentEv: Float get() = index * stepEv
}

data class FocusReticleState(
    val normalizedX: Float,
    val normalizedY: Float,
    val status: FocusStatus,
    val timestampMs: Long
)

enum class FocusStatus {
    FOCUSING,
    LOCKED,
    FAILED
}

data class HorizonReading(
    val rollDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val isLevel: Boolean = false,
    val isAvailable: Boolean = true
)

enum class CameraErrorState {
    NONE,
    NO_CAMERA_AVAILABLE,
    BIND_FAILED
}
