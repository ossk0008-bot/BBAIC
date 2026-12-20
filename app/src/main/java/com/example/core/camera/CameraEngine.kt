package com.example.core.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.CamcorderProfile
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.domain.model.CameraLensFacing
import com.example.domain.model.CaptureFormat
import com.example.domain.model.CaptureMode
import com.example.domain.model.ExposureInfo
import com.example.domain.model.FlashMode
import com.example.domain.model.ManualControlsState
import com.example.domain.model.PerformanceProfile
import com.example.domain.model.TorchState
import com.example.domain.model.VideoFrameRate
import com.example.domain.model.VideoQualityOption
import com.example.domain.model.ZoomStateInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

data class BoundCameraInfo(
    val cameraId: String,
    val hasFlashUnit: Boolean,
    val zoomState: ZoomStateInfo,
    val exposureInfo: ExposureInfo,
    val supportedVideoQualities: List<VideoQualityOption> = emptyList(),
    val supportedVideoFps: List<VideoFrameRate> = listOf(VideoFrameRate.FPS_30),
    val minFocusDistanceDiopters: Float = 0f,
    val rawOutputSupported: Boolean = false
)

data class CapturedPhotoResult(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val formatLabel: String,
    val cameraId: String?
)

/**
 * Full CameraX + Camera2 interop engine for Phases 1–4:
 * - Phase 1: Live preview, zoom, tap-to-focus/meter, EV bias, Off/Torch.
 * - Phase 2: Real ImageCapture (AUTO/ON/OFF flash), MediaStore JPEG saving, timer/burst/volume support.
 * - Phase 3: Pro Camera2 manual controls (ISO, shutter speed, manual focus, WB), RAW support check,
 *            lightweight ImageAnalysis for real luminance histogram & focus peaking.
 * - Phase 4: CameraX VideoCapture with verified real hardware qualities (720p/1080p/4K UHD),
 *            verified FPS ranges, EIS toggle, optional on-demand audio, and MediaStore MP4 output.
 */
class CameraEngine(private val context: Context) {

    private var cameraProvider: ProcessCameraProvider? = null
    private var activeCamera: Camera? = null
    private var activeCameraId: String? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private var livePhotoAnalyzer: LivePhotoBufferAnalyzer? = null
    private var horizonLockProcessor: HorizonLockSurfaceProcessor? = null
    private var analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val videoQualitiesCache = mutableMapOf<String, List<VideoQualityOption>>()

    private fun ensureAnalysisExecutor(): ExecutorService {
        if (analysisExecutor.isShutdown) {
            analysisExecutor = Executors.newSingleThreadExecutor()
        }
        return analysisExecutor
    }

    fun updateHorizonLockRoll(rollDegrees: Float) {
        horizonLockProcessor?.updateRollDegrees(rollDegrees)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    suspend fun bindSession(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        mode: CaptureMode,
        lensFacing: CameraLensFacing,
        performanceProfile: PerformanceProfile,
        flashMode: FlashMode,
        captureFormat: CaptureFormat,
        videoQuality: VideoQualityOption,
        videoFps: VideoFrameRate,
        videoEisEnabled: Boolean,
        videoHorizonLockEnabled: Boolean = false,
        enableProAnalysis: Boolean,
        computeHistogram: () -> Boolean,
        computePeaking: () -> Boolean,
        onProFrame: (ProAnalysisFrame) -> Unit,
        onLiveBufferUpdated: (frameCount: Int, spanMs: Long) -> Unit = { _, _ -> },
        onHorizonLockError: (String) -> Unit = {},
        onZoomChanged: (minRatio: Float, maxRatio: Float, currentRatio: Float, linearZoom: Float) -> Unit,
        onTorchChanged: (Boolean) -> Unit
    ): BoundCameraInfo {
        val provider = getCameraProvider()
        stopRecordingIfActive()
        livePhotoAnalyzer?.clear()
        livePhotoAnalyzer = null
        horizonLockProcessor?.release()
        horizonLockProcessor = null
        provider.unbindAll()
        imageCapture = null
        videoCapture = null

        val selector = CameraSelector.Builder()
            .requireLensFacing(
                if (lensFacing == CameraLensFacing.FRONT) {
                    CameraSelector.LENS_FACING_FRONT
                } else {
                    CameraSelector.LENS_FACING_BACK
                }
            )
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(buildPreviewResolutionSelector(performanceProfile))
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val camera = when (mode) {
            CaptureMode.VIDEO -> {
                val targetCameraId = resolveTargetCameraId(lensFacing)
                val videoProfilesAvailable = targetCameraId == null || hasAnyEncoderProfile(targetCameraId)
                if (!videoProfilesAvailable) {
                    // Camera/emulator reports zero EncoderProfiles: bind preview only (or live H-LOCK
                    // preview effect) so CameraX never crashes or spams E/CapabilitiesByQuality.
                    if (videoHorizonLockEnabled) {
                        val processor = HorizonLockSurfaceProcessor()
                        horizonLockProcessor = processor
                        val effect = processor.createCameraEffect(targetPreviewOnly = true) { err ->
                            onHorizonLockError(err.message ?: "Horizon Lock GPU effect unavailable on this device.")
                        }
                        val group = UseCaseGroup.Builder()
                            .addUseCase(preview)
                            .addEffect(effect)
                            .build()
                        runCatching {
                            provider.bindToLifecycle(lifecycleOwner, selector, group)
                        }.getOrElse { err ->
                            processor.release()
                            horizonLockProcessor = null
                            onHorizonLockError(err.message ?: "Horizon Lock unsupported on this preview.")
                            provider.bindToLifecycle(lifecycleOwner, selector, preview)
                        }
                    } else {
                        provider.bindToLifecycle(lifecycleOwner, selector, preview)
                    }
                } else {
                    val recorder = Recorder.Builder()
                        .setQualitySelector(buildVideoQualitySelector(videoQuality))
                        .build()
                    val vCap = VideoCapture.Builder(recorder)
                        .setVideoStabilizationEnabled(videoEisEnabled)
                        .setTargetFrameRate(Range(videoFps.fps, videoFps.fps))
                        .build()
                    videoCapture = vCap
                    val boundVideoCamera = if (videoHorizonLockEnabled) {
                        val processor = HorizonLockSurfaceProcessor()
                        horizonLockProcessor = processor
                        val effect = processor.createCameraEffect { err ->
                            onHorizonLockError(err.message ?: "Horizon Lock GPU effect unavailable on this device.")
                        }
                        val group = UseCaseGroup.Builder()
                            .addUseCase(preview)
                            .addUseCase(vCap)
                            .addEffect(effect)
                            .build()
                        runCatching {
                            provider.bindToLifecycle(lifecycleOwner, selector, group)
                        }.getOrElse { err ->
                            processor.release()
                            horizonLockProcessor = null
                            onHorizonLockError(err.message ?: "Horizon Lock unsupported; using standard video.")
                            runCatching {
                                provider.bindToLifecycle(lifecycleOwner, selector, preview, vCap)
                            }.getOrElse {
                                videoCapture = null
                                provider.bindToLifecycle(lifecycleOwner, selector, preview)
                            }
                        }
                    } else {
                        runCatching {
                            provider.bindToLifecycle(lifecycleOwner, selector, preview, vCap)
                        }.getOrElse {
                            videoCapture = null
                            provider.bindToLifecycle(lifecycleOwner, selector, preview)
                        }
                    }
                    boundVideoCamera
                }
            }
            CaptureMode.PRO -> {
                val iCapBuilder = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setFlashMode(mapFlashMode(flashMode))
                val iCap = iCapBuilder.build()
                imageCapture = iCap

                if (enableProAnalysis) {
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setResolutionStrategy(
                                    ResolutionStrategy(
                                        Size(320, 240),
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                                    )
                                )
                                .build()
                        )
                        .build()
                    analysis.setAnalyzer(
                        ensureAnalysisExecutor(),
                        FrameAnalyzer(
                            profile = performanceProfile,
                            computeHistogram = computeHistogram,
                            computePeaking = computePeaking,
                            onResult = onProFrame
                        )
                    )
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, iCap, analysis)
                } else {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, iCap)
                }
            }
            CaptureMode.LIVE -> {
                val iCap = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setFlashMode(mapFlashMode(flashMode))
                    .build()
                imageCapture = iCap

                val analyzer = LivePhotoBufferAnalyzer(
                    profile = performanceProfile,
                    onBufferUpdated = onLiveBufferUpdated
                )
                livePhotoAnalyzer = analyzer

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    if (performanceProfile == PerformanceProfile.STANDARD) Size(480, 360) else Size(640, 480),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                                )
                            )
                            .build()
                    )
                    .build()
                analysis.setAnalyzer(ensureAnalysisExecutor(), analyzer)
                provider.bindToLifecycle(lifecycleOwner, selector, preview, iCap, analysis)
            }
            CaptureMode.PHOTO -> {
                val iCap = ImageCapture.Builder()
                    .setCaptureMode(
                        if (performanceProfile == PerformanceProfile.STANDARD) {
                            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                        } else {
                            ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                        }
                    )
                    .setFlashMode(mapFlashMode(flashMode))
                    .build()
                imageCapture = iCap
                provider.bindToLifecycle(lifecycleOwner, selector, preview, iCap)
            }
        }

        activeCamera = camera
        val c2Info = Camera2CameraInfo.from(camera.cameraInfo)
        val cameraId = runCatching { c2Info.cameraId }.getOrDefault("0")
        activeCameraId = cameraId

        // Apply flash strictly when hardware flash unit exists
        val hasFlash = camera.cameraInfo.hasFlashUnit()
        if (!hasFlash) {
            imageCapture?.flashMode = ImageCapture.FLASH_MODE_OFF
        }

        val supportedQualities = querySupportedVideoQualities(camera, cameraId)
        val supportedFps = querySupportedFps(c2Info)
        val minFocusDist = runCatching {
            c2Info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        }.getOrDefault(0f)
        val rawSupported = runCatching {
            val caps = c2Info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            caps?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW) == true
        }.getOrDefault(false)

        camera.cameraInfo.zoomState.observe(lifecycleOwner) { state ->
            onZoomChanged(state.minZoomRatio, state.maxZoomRatio, state.zoomRatio, state.linearZoom)
        }
        camera.cameraInfo.torchState.observe(lifecycleOwner) { rawState ->
            onTorchChanged(rawState == androidx.camera.core.TorchState.ON)
        }

        val z = camera.cameraInfo.zoomState.value
        val exp = camera.cameraInfo.exposureState
        val evRange = exp.exposureCompensationRange
        val step = exp.exposureCompensationStep.toFloat()

        return BoundCameraInfo(
            cameraId = cameraId,
            hasFlashUnit = hasFlash,
            zoomState = ZoomStateInfo(
                currentRatio = z?.zoomRatio ?: 1f,
                minRatio = z?.minZoomRatio ?: 1f,
                maxRatio = z?.maxZoomRatio ?: 1f,
                linearZoom = z?.linearZoom ?: 0f
            ),
            exposureInfo = ExposureInfo(
                index = exp.exposureCompensationIndex,
                minIndex = evRange.lower,
                maxIndex = evRange.upper,
                stepEv = if (exp.isExposureCompensationSupported) step else 0f
            ),
            supportedVideoQualities = supportedQualities,
            supportedVideoFps = supportedFps,
            minFocusDistanceDiopters = minFocusDist,
            rawOutputSupported = rawSupported
        )
    }

    fun updateFlashMode(flashMode: FlashMode) {
        val camera = activeCamera ?: return
        imageCapture?.flashMode = if (camera.cameraInfo.hasFlashUnit()) {
            mapFlashMode(flashMode)
        } else {
            ImageCapture.FLASH_MODE_OFF
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun applyManualControls(manual: ManualControlsState) {
        val camera = activeCamera ?: return
        val c2Control = Camera2CameraControl.from(camera.cameraControl)
        val builder = CaptureRequestOptions.Builder()

        // White balance preset
        builder.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, manual.whiteBalance.camera2AwbMode)

        // Manual ISO / Shutter speed
        if (manual.isoAuto && manual.shutterAuto) {
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        } else {
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            if (!manual.isoAuto) {
                builder.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, manual.isoValue)
            }
            if (!manual.shutterAuto) {
                builder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, manual.shutterTimeNs)
            }
        }

        // Manual focus distance
        if (manual.focusAuto) {
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        } else {
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            builder.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, manual.focusDistanceDiopters)
        }

        c2Control.setCaptureRequestOptions(builder.build())
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun clearManualControls() {
        val camera = activeCamera ?: return
        runCatching {
            Camera2CameraControl.from(camera.cameraControl).clearCaptureRequestOptions()
        }
    }

    fun triggerLivePhotoWindow(
        postDurationMs: Long = 1500L,
        onComplete: (List<LivePhotoFrame>) -> Unit
    ) {
        val analyzer = livePhotoAnalyzer
        if (analyzer == null) {
            onComplete(emptyList())
            return
        }
        analyzer.triggerCaptureWindow(postDurationMs = postDurationMs, onComplete = onComplete)
    }

    fun capturePhoto(
        requestedFormat: CaptureFormat,
        onSaved: (CapturedPhotoResult) -> Unit,
        onError: (String) -> Unit
    ) {
        val iCap = imageCapture ?: run {
            onError("ImageCapture is not active in the current mode.")
            return
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val name = "BBAIC_$timestamp.jpg"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/BBAIC")
            }
        }
        val outputOptions = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values
        ).build()

        iCap.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    val savedUri = outputFileResults.savedUri ?: run {
                        onError("Photo captured, but MediaStore did not return a URI.")
                        return
                    }
                    // CameraX ImageCapture saves JPEG reliably across all API 24+ hardware.
                    val formatNote = if (requestedFormat == CaptureFormat.JPEG) "JPEG" else "JPEG"
                    onSaved(
                        CapturedPhotoResult(
                            uri = savedUri,
                            displayName = name,
                            mimeType = "image/jpeg",
                            formatLabel = formatNote,
                            cameraId = activeCameraId
                        )
                    )
                }

                override fun onError(exception: ImageCaptureException) {
                    onError(exception.message ?: "Photo capture failed.")
                }
            }
        )
    }

    @SuppressLint("MissingPermission")
    fun startVideoRecording(
        withAudio: Boolean,
        onStarted: () -> Unit,
        onFinalized: (Uri?, String, Long, String?) -> Unit
    ) {
        val vCap = videoCapture ?: run {
            onFinalized(
                null,
                "",
                0L,
                "Video recording unavailable: this camera reports no supported encoder profiles."
            )
            return
        }
        stopRecordingIfActive()

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = "BBAIC_$timestamp.mp4"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/BBAIC")
            }
        }
        val mediaStoreOutput = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()

        var pending = vCap.output.prepareRecording(context, mediaStoreOutput)
        if (withAudio) {
            pending = pending.withAudioEnabled()
        }

        val startTime = System.currentTimeMillis()
        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> onStarted()
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    val durationMs = (System.currentTimeMillis() - startTime).coerceAtLeast(0L)
                    if (event.hasError()) {
                        onFinalized(null, name, durationMs, "Recording stopped with error code ${event.error}.")
                    } else {
                        onFinalized(event.outputResults.outputUri, name, durationMs, null)
                    }
                }
            }
        }
    }

    fun stopRecordingIfActive() {
        runCatching { activeRecording?.stop() }
        activeRecording = null
    }

    fun setZoomRatio(ratio: Float) {
        val camera = activeCamera ?: return
        val state = camera.cameraInfo.zoomState.value
        val clamped = if (state != null) ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio) else ratio
        camera.cameraControl.setZoomRatio(clamped)
    }

    fun setLinearZoom(linearZoom: Float) {
        activeCamera?.cameraControl?.setLinearZoom(linearZoom.coerceIn(0f, 1f))
    }

    fun setExposureCompensationIndex(index: Int) {
        val camera = activeCamera ?: return
        val exp = camera.cameraInfo.exposureState
        if (!exp.isExposureCompensationSupported) return
        val range = exp.exposureCompensationRange
        camera.cameraControl.setExposureCompensationIndex(index.coerceIn(range.lower, range.upper))
    }

    fun setTorchEnabled(enabled: Boolean): TorchState {
        val camera = activeCamera ?: return TorchState.UNAVAILABLE
        if (!camera.cameraInfo.hasFlashUnit()) return TorchState.UNAVAILABLE
        camera.cameraControl.enableTorch(enabled)
        return if (enabled) TorchState.ON else TorchState.OFF
    }

    fun triggerTapToFocus(
        previewView: PreviewView,
        x: Float,
        y: Float,
        onResult: (Boolean) -> Unit
    ) {
        val camera = activeCamera ?: return onResult(false)
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        )
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()

        val future = camera.cameraControl.startFocusAndMetering(action)
        future.addListener(
            {
                val focused = runCatching { future.get().isFocusSuccessful }.getOrDefault(false)
                onResult(focused)
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    fun unbind() {
        stopRecordingIfActive()
        livePhotoAnalyzer?.clear()
        livePhotoAnalyzer = null
        horizonLockProcessor?.release()
        horizonLockProcessor = null
        runCatching { cameraProvider?.unbindAll() }
        activeCamera = null
        imageCapture = null
        videoCapture = null
    }

    /**
     * Permanently releases camera bindings and shuts down the background ImageAnalysis executor.
     */
    fun release() {
        unbind()
        runCatching { analysisExecutor.shutdownNow() }
    }

    private fun querySupportedVideoQualities(camera: Camera, cameraId: String): List<VideoQualityOption> {
        videoQualitiesCache[cameraId]?.let { return it }
        if (!hasAnyEncoderProfile(cameraId)) {
            videoQualitiesCache[cameraId] = emptyList()
            return emptyList()
        }
        val raw = runCatching { QualitySelector.getSupportedQualities(camera.cameraInfo) }.getOrDefault(emptyList())
        val out = mutableListOf<VideoQualityOption>()
        if (raw.contains(Quality.HD)) out += VideoQualityOption.HD
        if (raw.contains(Quality.FHD)) out += VideoQualityOption.FHD
        if (raw.contains(Quality.UHD)) out += VideoQualityOption.UHD
        videoQualitiesCache[cameraId] = out
        return out
    }

    private fun resolveTargetCameraId(lensFacing: CameraLensFacing): String? = runCatching {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
        val desiredFacing = if (lensFacing == CameraLensFacing.FRONT) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        manager.cameraIdList.firstOrNull { id ->
            manager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.LENS_FACING) == desiredFacing
        }
    }.getOrNull()

    private fun hasAnyEncoderProfile(cameraId: String): Boolean = Companion.hasAnyEncoderProfile(cameraId)

    companion object {
        private val STANDARD_PROFILE_QUALITIES = intArrayOf(
            CamcorderProfile.QUALITY_2160P,
            CamcorderProfile.QUALITY_1080P,
            CamcorderProfile.QUALITY_720P,
            CamcorderProfile.QUALITY_480P,
            CamcorderProfile.QUALITY_HIGH,
            CamcorderProfile.QUALITY_LOW
        )

        /**
         * Checks whether Android exposes at least one valid EncoderProfiles / CamcorderProfile
         * entry for [cameraId] before invoking CameraX Recorder / QualitySelector (avoiding
         * repeated `E/CapabilitiesByQuality: No supported EncoderProfiles` errors on cameras
         * or emulators that lack video encoder profiles).
         */
        @Suppress("DEPRECATION")
        fun hasAnyEncoderProfile(cameraId: String): Boolean {
            if (cameraId.isBlank()) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val foundModern = STANDARD_PROFILE_QUALITIES.any { q ->
                    runCatching {
                        CamcorderProfile.getAll(cameraId, q)?.videoProfiles?.isNotEmpty() == true
                    }.getOrDefault(false)
                }
                if (foundModern) return true
            }
            val intId = cameraId.toIntOrNull() ?: return false
            return STANDARD_PROFILE_QUALITIES.any { q ->
                runCatching { CamcorderProfile.hasProfile(intId, q) }.getOrDefault(false)
            }
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun querySupportedFps(info: Camera2CameraInfo): List<VideoFrameRate> {
        val ranges = runCatching {
            info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
        }.getOrNull() ?: return listOf(VideoFrameRate.FPS_30)

        return VideoFrameRate.entries.filter { target ->
            ranges.any { range -> range.lower <= target.fps && range.upper >= target.fps }
        }.ifEmpty { listOf(VideoFrameRate.FPS_30) }
    }

    private fun buildVideoQualitySelector(preferred: VideoQualityOption): QualitySelector {
        val q = when (preferred) {
            VideoQualityOption.HD -> Quality.HD
            VideoQualityOption.FHD -> Quality.FHD
            VideoQualityOption.UHD -> Quality.UHD
        }
        return QualitySelector.from(
            q,
            androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(q)
        )
    }

    private fun buildPreviewResolutionSelector(profile: PerformanceProfile): ResolutionSelector {
        val preferredSize = when (profile) {
            PerformanceProfile.STANDARD -> Size(1280, 720)
            PerformanceProfile.PRO -> Size(1920, 1080)
        }
        return ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(
                    preferredSize,
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()
    }

    private fun mapFlashMode(mode: FlashMode): Int = when (mode) {
        FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
        FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
        FlashMode.ON -> ImageCapture.FLASH_MODE_ON
    }

    private suspend fun getCameraProvider(): ProcessCameraProvider {
        cameraProvider?.let { return it }
        return suspendCancellableCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    runCatching { future.get() }
                        .onSuccess {
                            cameraProvider = it
                            cont.resume(it)
                        }
                        .onFailure { cont.resumeWithException(it) }
                },
                ContextCompat.getMainExecutor(context)
            )
        }
    }
}
