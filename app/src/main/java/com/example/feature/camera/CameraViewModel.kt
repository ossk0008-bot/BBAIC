package com.example.feature.camera

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.camera.BoundCameraInfo
import com.example.core.camera.CameraCapabilitiesManager
import com.example.core.camera.CapturedPhotoResult
import com.example.core.camera.ProAnalysisFrame
import com.example.core.camera.StorageEstimator
import com.example.core.image.EditorPreset
import com.example.data.local.MediaItemEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.CameraErrorState
import com.example.domain.model.CameraLensFacing
import com.example.domain.model.CaptureFormat
import com.example.domain.model.CaptureMode
import com.example.domain.model.CaptureTimer
import com.example.domain.model.DeviceCameraCapabilities
import com.example.domain.model.ExposureInfo
import com.example.domain.model.FlashMode
import com.example.domain.model.FocusReticleState
import com.example.domain.model.FocusStatus
import com.example.domain.model.GridMode
import com.example.domain.model.HorizonReading
import com.example.domain.model.LensStop
import com.example.domain.model.ManualControlsState
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.domain.model.PerformanceProfile
import com.example.domain.model.StorageEstimate
import com.example.domain.model.TorchState
import com.example.domain.model.VideoFrameRate
import com.example.domain.model.VideoQualityOption
import com.example.domain.model.WhiteBalancePreset
import com.example.domain.model.ZoomKind
import com.example.domain.model.ZoomStateInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CameraUiState(
    val captureMode: CaptureMode = CaptureMode.PHOTO,
    val lensFacing: CameraLensFacing = CameraLensFacing.BACK,
    val activeCameraId: String? = null,
    val hasFlashUnit: Boolean = false,
    val flashMode: FlashMode = FlashMode.OFF,
    val torchState: TorchState = TorchState.UNAVAILABLE,
    val captureTimer: CaptureTimer = CaptureTimer.OFF,
    val countdownSeconds: Int = 0,
    val isCapturing: Boolean = false,
    val burstProgressText: String? = null,
    val shutterFlashVisible: Boolean = false,
    val zoomState: ZoomStateInfo = ZoomStateInfo(),
    val lensStops: List<LensStop> = emptyList(),
    val exposureInfo: ExposureInfo = ExposureInfo(),
    val gridMode: GridMode = GridMode.RULE_OF_THIRDS,
    val showHorizonLevel: Boolean = true,
    val uiOrientationLocked: Boolean = false,
    val volumeShutterEnabled: Boolean = true,
    val performanceProfile: PerformanceProfile = PerformanceProfile.STANDARD,
    val horizonReading: HorizonReading = HorizonReading(),
    val focusReticle: FocusReticleState? = null,
    val isZoomSliderExpanded: Boolean = false,
    // Phase 3 Pro state
    val manualControls: ManualControlsState = ManualControlsState(),
    val selectedLutPreset: EditorPreset = EditorPreset.ORIGINAL,
    val proAnalysisFrame: ProAnalysisFrame = ProAnalysisFrame(),
    val minFocusDistanceDiopters: Float = 0f,
    val rawOutputSupported: Boolean = false,
    // Phase 5 Live Photo state
    val liveBufferFrameCount: Int = 0,
    val liveBufferSpanMs: Long = 0L,
    val isEncodingLivePhoto: Boolean = false,
    // Phase 4 Video state
    val videoQuality: VideoQualityOption = VideoQualityOption.FHD,
    val supportedVideoQualities: List<VideoQualityOption> = listOf(VideoQualityOption.HD, VideoQualityOption.FHD),
    val videoFps: VideoFrameRate = VideoFrameRate.FPS_30,
    val supportedVideoFps: List<VideoFrameRate> = listOf(VideoFrameRate.FPS_30),
    val videoEisEnabled: Boolean = true,
    val videoHorizonLockEnabled: Boolean = false,
    val videoAudioEnabled: Boolean = false,
    val isRecordingVideo: Boolean = false,
    val recordingElapsedSeconds: Int = 0,
    val storageEstimate: StorageEstimate = StorageEstimate(),
    // Live AI Enhance (Groq proxy, opt-in)
    val groqProxyBaseUrl: String = "",
    val primaryVisionModelId: String = com.example.domain.model.GroqModelDefaults.INITIAL_VISION_AND_TEXT_MODEL,
    val aiUploadConsentRequired: Boolean = true,
    val liveEnhance: com.example.core.ai.LiveEnhanceSnapshot = com.example.core.ai.LiveEnhanceSnapshot(),
    val showLiveEnhanceConsentDialog: Boolean = false,
    val liveEnhanceConsentGrantedForSession: Boolean = false,
    // Gallery & Sheets
    val latestCapturedItem: MediaItemModel? = null,
    val capabilities: DeviceCameraCapabilities? = null,
    val selectedCapabilityCameraId: String? = null,
    val isCapabilitiesSheetOpen: Boolean = false,
    val statusBannerMessage: String? = null,
    val errorState: CameraErrorState = CameraErrorState.NONE,
    val errorMessage: String? = null
)

class CameraViewModel(
    private val settingsRepository: SettingsRepository,
    private val mediaRepository: MediaRepository,
    private val capabilitiesManager: CameraCapabilitiesManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var reticleClearJob: Job? = null
    private var bannerClearJob: Job? = null
    private var recordingTimerJob: Job? = null
    private var countdownJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings: AppSettings ->
                _uiState.update {
                    it.copy(
                        gridMode = settings.gridMode,
                        showHorizonLevel = settings.showHorizonLevel,
                        uiOrientationLocked = settings.uiOrientationLocked,
                        volumeShutterEnabled = settings.volumeShutterEnabled,
                        performanceProfile = settings.performanceProfile,
                        groqProxyBaseUrl = settings.groqProxyBaseUrl,
                        primaryVisionModelId = settings.primaryVisionTextModelId,
                        aiUploadConsentRequired = settings.aiUploadConsentRequired
                    )
                }
            }
        }
        viewModelScope.launch {
            mediaRepository.latestItem.collect { latest ->
                _uiState.update { it.copy(latestCapturedItem = latest) }
            }
        }
        refreshCapabilities()
        refreshStorageEstimate()
    }

    fun refreshCapabilities(activeCameraId: String? = _uiState.value.activeCameraId) {
        val inspected = capabilitiesManager.inspectAll(activeCameraId)
        val activeCap = inspected.activeCamera
        val zoom = _uiState.value.zoomState
        val stops = capabilitiesManager.buildLensStops(activeCap, zoom.minRatio, zoom.maxRatio)
        _uiState.update {
            it.copy(
                capabilities = inspected,
                selectedCapabilityCameraId = it.selectedCapabilityCameraId ?: inspected.activeCameraId,
                lensStops = stops
            )
        }
    }

    fun refreshStorageEstimate() {
        val q = _uiState.value.videoQuality
        _uiState.update { it.copy(storageEstimate = StorageEstimator.estimate(q)) }
    }

    fun onCameraBound(info: BoundCameraInfo) {
        val inspected = capabilitiesManager.inspectAll(info.cameraId)
        val activeCap = inspected.cameras.firstOrNull { it.cameraId == info.cameraId } ?: inspected.activeCamera
        val stops = capabilitiesManager.buildLensStops(activeCap, info.zoomState.minRatio, info.zoomState.maxRatio)
        val opticalRatios = stops.filter { it.kind != ZoomKind.DIGITAL }.map { it.targetZoomRatio }
        val zoomKind = ZoomStateInfo.classifyZoom(info.zoomState.currentRatio, opticalRatios, false)

        val resolvedQuality = when {
            info.supportedVideoQualities.isEmpty() -> _uiState.value.videoQuality
            info.supportedVideoQualities.contains(_uiState.value.videoQuality) -> _uiState.value.videoQuality
            else -> info.supportedVideoQualities.last()
        }
        val resolvedFps = if (info.supportedVideoFps.contains(_uiState.value.videoFps)) {
            _uiState.value.videoFps
        } else {
            info.supportedVideoFps.firstOrNull() ?: VideoFrameRate.FPS_30
        }

        _uiState.update {
            it.copy(
                activeCameraId = info.cameraId,
                selectedCapabilityCameraId = info.cameraId,
                hasFlashUnit = info.hasFlashUnit,
                flashMode = if (info.hasFlashUnit) it.flashMode else FlashMode.OFF,
                torchState = if (info.hasFlashUnit) TorchState.OFF else TorchState.UNAVAILABLE,
                capabilities = inspected,
                lensStops = stops,
                zoomState = info.zoomState.copy(activeKind = zoomKind),
                exposureInfo = info.exposureInfo,
                minFocusDistanceDiopters = info.minFocusDistanceDiopters,
                rawOutputSupported = info.rawOutputSupported,
                supportedVideoQualities = info.supportedVideoQualities,
                videoQuality = resolvedQuality,
                supportedVideoFps = info.supportedVideoFps.ifEmpty { listOf(VideoFrameRate.FPS_30) },
                videoFps = resolvedFps,
                storageEstimate = StorageEstimator.estimate(resolvedQuality),
                errorState = CameraErrorState.NONE,
                errorMessage = null
            )
        }
    }

    fun onCameraBindFailed(message: String) {
        _uiState.update {
            it.copy(
                errorState = CameraErrorState.BIND_FAILED,
                errorMessage = message,
                torchState = TorchState.UNAVAILABLE
            )
        }
    }

    fun onModeSelected(mode: CaptureMode) {
        if (_uiState.value.isRecordingVideo) return
        _uiState.update {
            it.copy(
                captureMode = mode,
                focusReticle = null,
                countdownSeconds = 0,
                burstProgressText = null
            )
        }
        if (mode == CaptureMode.VIDEO) refreshStorageEstimate()
    }

    fun onCycleFlash() {
        val state = _uiState.value
        if (!state.hasFlashUnit) {
            showBanner("No flash unit on this lens.")
            return
        }
        _uiState.update { it.copy(flashMode = it.flashMode.next()) }
    }

    fun onCycleTimer() {
        _uiState.update { it.copy(captureTimer = it.captureTimer.next()) }
    }

    fun onToggleOrientationLock() {
        val next = !_uiState.value.uiOrientationLocked
        viewModelScope.launch { settingsRepository.updateUiOrientationLocked(next) }
        showBanner(if (next) "UI orientation locked" else "UI orientation unlocked (auto-rotate)")
    }

    fun triggerTimerThenAction(onFire: () -> Unit) {
        val timer = _uiState.value.captureTimer
        if (timer == CaptureTimer.OFF) {
            onFire()
            return
        }
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            for (sec in timer.seconds downTo 1) {
                _uiState.update { it.copy(countdownSeconds = sec) }
                delay(1000)
            }
            _uiState.update { it.copy(countdownSeconds = 0) }
            onFire()
        }
    }

    fun onPhotoCaptureStarted() {
        _uiState.update { it.copy(isCapturing = true, shutterFlashVisible = true) }
        viewModelScope.launch {
            delay(110)
            _uiState.update { it.copy(shutterFlashVisible = false) }
        }
    }

    fun onPhotoSaved(result: CapturedPhotoResult, showToast: Boolean = true) {
        _uiState.update { it.copy(isCapturing = false) }
        val activeCap = _uiState.value.capabilities?.activeCamera
        val manual = _uiState.value.manualControls
        val capturedRoll = if (_uiState.value.horizonReading.isAvailable) {
            _uiState.value.horizonReading.rollDegrees
        } else {
            null
        }
        viewModelScope.launch {
            mediaRepository.insertCapturedItem(
                MediaItemEntity(
                    uriString = result.uri.toString(),
                    displayName = result.displayName,
                    mimeType = result.mimeType,
                    mediaType = MediaType.PHOTO.name,
                    captureFormat = result.formatLabel,
                    width = activeCap?.maxJpegSize?.first ?: 0,
                    height = activeCap?.maxJpegSize?.second ?: 0,
                    durationMs = 0L,
                    sizeBytes = 0L,
                    cameraId = result.cameraId,
                    iso = if (!manual.isoAuto) manual.isoValue else null,
                    exposureTimeNs = if (!manual.shutterAuto) manual.shutterTimeNs else null,
                    focalLengthMm = activeCap?.focalLengthsMm?.firstOrNull(),
                    isFavorite = false,
                    isOwnedByApp = true,
                    createdAtMs = System.currentTimeMillis(),
                    capturedRollDegrees = capturedRoll
                )
            )
        }
        if (showToast) showBanner("Saved ${result.displayName}")
    }

    fun onLiveBufferUpdated(frameCount: Int, spanMs: Long) {
        _uiState.update { it.copy(liveBufferFrameCount = frameCount, liveBufferSpanMs = spanMs) }
    }

    fun setEncodingLivePhoto(encoding: Boolean) {
        _uiState.update { it.copy(isEncodingLivePhoto = encoding, isCapturing = encoding) }
    }

    fun onLivePhotoSaved(
        stillResult: CapturedPhotoResult,
        clipUri: Uri?,
        clipDurationMs: Long,
        rollDegrees: Float?,
        formatLabel: String? = null,
        mimeType: String? = null,
        displayNameOverride: String? = null
    ) {
        _uiState.update { it.copy(isEncodingLivePhoto = false, isCapturing = false) }
        val activeCap = _uiState.value.capabilities?.activeCamera
        val finalFormat = formatLabel ?: if (clipUri != null) "LIVE" else "JPEG"
        val isLive = clipUri != null || finalFormat.startsWith("LIVE")
        val finalDisplay = displayNameOverride ?: stillResult.displayName
        val finalMime = mimeType ?: stillResult.mimeType
        viewModelScope.launch {
            mediaRepository.insertCapturedItem(
                MediaItemEntity(
                    uriString = stillResult.uri.toString(),
                    displayName = finalDisplay,
                    mimeType = finalMime,
                    mediaType = if (isLive) MediaType.LIVE_PHOTO.name else MediaType.PHOTO.name,
                    captureFormat = finalFormat,
                    width = activeCap?.maxJpegSize?.first ?: 0,
                    height = activeCap?.maxJpegSize?.second ?: 0,
                    durationMs = clipDurationMs,
                    sizeBytes = 0L,
                    cameraId = stillResult.cameraId,
                    iso = null,
                    exposureTimeNs = null,
                    focalLengthMm = activeCap?.focalLengthsMm?.firstOrNull(),
                    isFavorite = false,
                    isOwnedByApp = true,
                    createdAtMs = System.currentTimeMillis(),
                    motionClipUriString = clipUri?.toString(),
                    capturedRollDegrees = rollDegrees
                )
            )
        }
        showBanner(
            if (isLive) "Saved $finalFormat to DCIM/BBAIC (${String.format(java.util.Locale.US, "%.1f", clipDurationMs / 1000f)}s)"
            else "Saved still JPEG (clip encoding unavailable)"
        )
    }

    fun onPhotoCaptureError(message: String) {
        _uiState.update { it.copy(isCapturing = false, burstProgressText = null) }
        showBanner(message)
    }

    fun onBurstProgress(current: Int, total: Int) {
        _uiState.update {
            it.copy(burstProgressText = if (current >= total) null else "Burst $current/$total")
        }
        if (current >= total) showBanner("Saved $total burst photos")
    }

    // --- Phase 3 Pro Manual Controls ---
    fun updateIso(isoAuto: Boolean, isoValue: Int = _uiState.value.manualControls.isoValue) {
        val range = _uiState.value.capabilities?.activeCamera?.isoRange
        val clamped = if (range != null) isoValue.coerceIn(range.first, range.second) else isoValue
        _uiState.update {
            it.copy(manualControls = it.manualControls.copy(isoAuto = isoAuto, isoValue = clamped))
        }
    }

    fun updateShutter(shutterAuto: Boolean, shutterTimeNs: Long = _uiState.value.manualControls.shutterTimeNs) {
        val range = _uiState.value.capabilities?.activeCamera?.exposureTimeRangeNs
        val clamped = if (range != null) shutterTimeNs.coerceIn(range.first, range.second) else shutterTimeNs
        _uiState.update {
            it.copy(manualControls = it.manualControls.copy(shutterAuto = shutterAuto, shutterTimeNs = clamped))
        }
    }

    fun updateFocus(focusAuto: Boolean, diopters: Float = _uiState.value.manualControls.focusDistanceDiopters) {
        val maxD = _uiState.value.minFocusDistanceDiopters.coerceAtLeast(0f)
        _uiState.update {
            it.copy(
                manualControls = it.manualControls.copy(
                    focusAuto = focusAuto,
                    focusDistanceDiopters = diopters.coerceIn(0f, maxD)
                )
            )
        }
    }

    fun updateWhiteBalance(wb: WhiteBalancePreset) {
        _uiState.update { it.copy(manualControls = it.manualControls.copy(whiteBalance = wb)) }
    }

    fun selectCaptureFormat(format: CaptureFormat) {
        val activeCap = _uiState.value.capabilities?.activeCamera
        when (format) {
            CaptureFormat.JPEG -> {
                _uiState.update { it.copy(manualControls = it.manualControls.copy(captureFormat = format)) }
            }
            CaptureFormat.RAW -> {
                if (activeCap?.formatSupport?.rawDngSupported == true) {
                    showBanner("RAW DNG hardware verified; CameraX JPEG saved until DNG stream binds.")
                    _uiState.update { it.copy(manualControls = it.manualControls.copy(captureFormat = format)) }
                } else {
                    showBanner("RAW DNG not supported on this lens.")
                }
            }
            CaptureFormat.HEIF -> {
                if (activeCap?.formatSupport?.heifEncodeSupported == true) {
                    showBanner("HEIF encoder verified (API 29+); JPEG baseline saved for compatibility.")
                    _uiState.update { it.copy(manualControls = it.manualControls.copy(captureFormat = format)) }
                } else {
                    showBanner("HEIF encoding requires API 29+ and hardware codec support.")
                }
            }
        }
    }

    fun toggleHistogram() {
        _uiState.update { it.copy(manualControls = it.manualControls.copy(showHistogram = !it.manualControls.showHistogram)) }
    }

    fun toggleFocusPeaking() {
        _uiState.update { it.copy(manualControls = it.manualControls.copy(showFocusPeaking = !it.manualControls.showFocusPeaking)) }
    }

    fun selectLutPreset(preset: EditorPreset) {
        _uiState.update { it.copy(selectedLutPreset = preset) }
        showBanner(if (preset == EditorPreset.ORIGINAL) "LUT off" else "LUT: ${preset.label}")
    }

    fun onProFrameAnalyzed(frame: ProAnalysisFrame) {
        _uiState.update { it.copy(proAnalysisFrame = frame) }
    }

    /**
     * Applies AI Photographer coaching suggestions to Pro manual controls ONLY when
     * the user explicitly approves them in the AI Photographer screen.
     */
    fun applyAiSuggestedSettings(suggested: com.example.domain.model.AiSuggestedSettings) {
        suggested.iso?.let { updateIso(isoAuto = false, isoValue = it) }
        suggested.shutterSpeedDenom?.takeIf { it > 0 }?.let { denom ->
            updateShutter(shutterAuto = false, shutterTimeNs = 1_000_000_000L / denom)
        }
        suggested.whiteBalanceHint?.let { hint ->
            val preset = WhiteBalancePreset.entries.firstOrNull {
                it.name.equals(hint, ignoreCase = true) || it.label.equals(hint, ignoreCase = true)
            }
            if (preset != null) updateWhiteBalance(preset)
        }
        suggested.exposureCompensationEv?.let { targetEv ->
            val exp = _uiState.value.exposureInfo
            if (exp.isSupported && exp.stepEv > 0f) {
                val idx = kotlin.math.round(targetEv / exp.stepEv).toInt()
                onExposureIndexChanged(idx)
            }
        }
        _uiState.update { it.copy(captureMode = CaptureMode.PRO) }
        showBanner("Applied AI-suggested settings in PRO mode.")
    }

    // --- Phase 4 Video Controls ---
    fun selectVideoQuality(quality: VideoQualityOption) {
        if (_uiState.value.isRecordingVideo) return
        _uiState.update {
            it.copy(
                videoQuality = quality,
                storageEstimate = StorageEstimator.estimate(quality)
            )
        }
    }

    fun selectVideoFps(fps: VideoFrameRate) {
        if (_uiState.value.isRecordingVideo) return
        _uiState.update { it.copy(videoFps = fps) }
    }

    fun toggleVideoEis() {
        if (_uiState.value.isRecordingVideo) return
        _uiState.update { it.copy(videoEisEnabled = !it.videoEisEnabled) }
    }

    fun toggleVideoHorizonLock() {
        if (_uiState.value.isRecordingVideo) return
        val next = !_uiState.value.videoHorizonLockEnabled
        _uiState.update { it.copy(videoHorizonLockEnabled = next) }
        showBanner(if (next) "H-LOCK ON — video horizon stabilized (±35°)" else "H-LOCK OFF")
    }

    fun onHorizonLockFailed(message: String) {
        _uiState.update { it.copy(videoHorizonLockEnabled = false) }
        showBanner("H-Lock fallback: $message")
    }

    // --- Live Groq AI Enhance ---
    fun onToggleLiveEnhance() {
        val s = _uiState.value
        if (s.liveEnhance.isActive) {
            _uiState.update {
                it.copy(
                    liveEnhance = com.example.core.ai.LiveEnhanceSnapshot(isActive = false),
                    showLiveEnhanceConsentDialog = false
                )
            }
            return
        }
        if (s.groqProxyBaseUrl.isBlank()) {
            showBanner("Configure HTTPS Groq proxy URL in Settings for AI LIVE.")
            return
        }
        if (s.aiUploadConsentRequired && !s.liveEnhanceConsentGrantedForSession) {
            _uiState.update { it.copy(showLiveEnhanceConsentDialog = true) }
        } else {
            _uiState.update {
                it.copy(liveEnhance = it.liveEnhance.copy(isActive = true, statusNote = "Analyzing live scene…"))
            }
        }
    }

    fun dismissLiveEnhanceConsent() {
        _uiState.update { it.copy(showLiveEnhanceConsentDialog = false) }
    }

    fun confirmLiveEnhanceConsent() {
        _uiState.update {
            it.copy(
                showLiveEnhanceConsentDialog = false,
                liveEnhanceConsentGrantedForSession = true,
                liveEnhance = it.liveEnhance.copy(isActive = true, statusNote = "Analyzing live scene…")
            )
        }
    }

    fun onLiveEnhanceRequestStarted() {
        _uiState.update {
            it.copy(liveEnhance = it.liveEnhance.copy(isRequestInFlight = true))
        }
    }

    fun onLiveEnhanceResult(result: com.example.domain.model.AiResult<com.example.domain.model.AiPhotoAnalysis>) {
        _uiState.update { cur ->
            when (result) {
                is com.example.domain.model.AiResult.Success -> cur.copy(
                    liveEnhance = cur.liveEnhance.copy(
                        isRequestInFlight = false,
                        latestAnalysis = result.data,
                        headlineTip = com.example.core.ai.LiveEnhanceController.buildHeadlineTip(result.data),
                        statusNote = null,
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                )
                is com.example.domain.model.AiResult.Error -> cur.copy(
                    liveEnhance = cur.liveEnhance.copy(
                        isRequestInFlight = false,
                        statusNote = result.safeMessage
                    )
                )
            }
        }
    }

    fun setVideoAudioEnabled(enabled: Boolean) {
        if (_uiState.value.isRecordingVideo) return
        _uiState.update { it.copy(videoAudioEnabled = enabled) }
    }

    fun onVideoRecordingStarted() {
        recordingTimerJob?.cancel()
        _uiState.update { it.copy(isRecordingVideo = true, recordingElapsedSeconds = 0) }
        recordingTimerJob = viewModelScope.launch {
            while (true) {
                delay(1000)
                _uiState.update { it.copy(recordingElapsedSeconds = it.recordingElapsedSeconds + 1) }
            }
        }
    }

    fun onVideoRecordingFinalized(uri: Uri?, displayName: String, durationMs: Long, error: String?) {
        recordingTimerJob?.cancel()
        _uiState.update { it.copy(isRecordingVideo = false, recordingElapsedSeconds = 0) }
        refreshStorageEstimate()
        if (error != null || uri == null) {
            showBanner(error ?: "Video recording failed.")
            return
        }
        val activeCap = _uiState.value.capabilities?.activeCamera
        val quality = _uiState.value.videoQuality
        val (w, h) = when (quality) {
            VideoQualityOption.HD -> 1280 to 720
            VideoQualityOption.FHD -> 1920 to 1080
            VideoQualityOption.UHD -> 3840 to 2160
        }
        viewModelScope.launch {
            mediaRepository.insertCapturedItem(
                MediaItemEntity(
                    uriString = uri.toString(),
                    displayName = displayName,
                    mimeType = "video/mp4",
                    mediaType = MediaType.VIDEO.name,
                    captureFormat = "${quality.label} ${ _uiState.value.videoFps.fps}fps",
                    width = w,
                    height = h,
                    durationMs = durationMs,
                    sizeBytes = 0L,
                    cameraId = activeCap?.cameraId,
                    iso = null,
                    exposureTimeNs = null,
                    focalLengthMm = activeCap?.focalLengthsMm?.firstOrNull(),
                    isFavorite = false,
                    isOwnedByApp = true,
                    createdAtMs = System.currentTimeMillis()
                )
            )
        }
        showBanner("Saved $displayName")
    }

    // --- Shared Viewfinder State ---
    fun onZoomStateObserved(minRatio: Float, maxRatio: Float, currentRatio: Float, linearZoom: Float) {
        val state = _uiState.value
        val activeCap = state.capabilities?.activeCamera
        val stops = if (state.zoomState.minRatio != minRatio || state.zoomState.maxRatio != maxRatio || state.lensStops.isEmpty()) {
            capabilitiesManager.buildLensStops(activeCap, minRatio, maxRatio)
        } else {
            state.lensStops
        }
        val opticalRatios = stops.filter { it.kind != ZoomKind.DIGITAL }.map { it.targetZoomRatio }
        val matchingPhysical = stops.firstOrNull {
            it.physicalCameraId != null && kotlin.math.abs(it.targetZoomRatio - currentRatio) <= 0.04f
        }
        val kind = ZoomStateInfo.classifyZoom(currentRatio, opticalRatios, matchingPhysical != null)

        _uiState.update {
            it.copy(
                lensStops = stops,
                zoomState = ZoomStateInfo(
                    currentRatio = currentRatio,
                    minRatio = minRatio,
                    maxRatio = maxRatio,
                    linearZoom = linearZoom,
                    activeKind = kind,
                    activePhysicalCameraId = matchingPhysical?.physicalCameraId
                )
            )
        }
    }

    fun onTorchObserved(isOn: Boolean) {
        _uiState.update {
            if (it.torchState == TorchState.UNAVAILABLE) it
            else it.copy(torchState = if (isOn) TorchState.ON else TorchState.OFF)
        }
    }

    fun onExposureIndexChanged(newIndex: Int) {
        _uiState.update { state ->
            val clamped = newIndex.coerceIn(state.exposureInfo.minIndex, state.exposureInfo.maxIndex)
            state.copy(exposureInfo = state.exposureInfo.copy(index = clamped))
        }
    }

    fun onFlipLens() {
        if (_uiState.value.isRecordingVideo) return
        _uiState.update {
            it.copy(
                lensFacing = if (it.lensFacing == CameraLensFacing.BACK) CameraLensFacing.FRONT else CameraLensFacing.BACK,
                torchState = TorchState.UNAVAILABLE,
                focusReticle = null
            )
        }
    }

    fun onCycleGrid() {
        val next = _uiState.value.gridMode.next()
        viewModelScope.launch { settingsRepository.updateGridMode(next) }
    }

    fun onToggleHorizon() {
        val next = !_uiState.value.showHorizonLevel
        viewModelScope.launch { settingsRepository.updateShowHorizonLevel(next) }
    }

    fun onHorizonReading(reading: HorizonReading) {
        _uiState.update { it.copy(horizonReading = reading) }
    }

    fun onToggleZoomSlider() {
        _uiState.update { it.copy(isZoomSliderExpanded = !it.isZoomSliderExpanded) }
    }

    fun onTapFocusStarted(normalizedX: Float, normalizedY: Float) {
        reticleClearJob?.cancel()
        _uiState.update {
            it.copy(
                focusReticle = FocusReticleState(
                    normalizedX = normalizedX.coerceIn(0.05f, 0.95f),
                    normalizedY = normalizedY.coerceIn(0.05f, 0.95f),
                    status = FocusStatus.FOCUSING,
                    timestampMs = System.currentTimeMillis()
                )
            )
        }
    }

    fun onTapFocusFinished(success: Boolean) {
        _uiState.update { state ->
            val current = state.focusReticle ?: return@update state
            state.copy(
                focusReticle = current.copy(status = if (success) FocusStatus.LOCKED else FocusStatus.FAILED)
            )
        }
        reticleClearJob?.cancel()
        reticleClearJob = viewModelScope.launch {
            delay(2200)
            _uiState.update { it.copy(focusReticle = null) }
        }
    }

    fun setCapabilitiesSheetOpen(open: Boolean) {
        if (open) refreshCapabilities()
        _uiState.update { it.copy(isCapabilitiesSheetOpen = open) }
    }

    fun selectCapabilityCamera(cameraId: String) {
        _uiState.update { it.copy(selectedCapabilityCameraId = cameraId) }
    }

    fun showBanner(message: String) {
        bannerClearJob?.cancel()
        _uiState.update { it.copy(statusBannerMessage = message) }
        bannerClearJob = viewModelScope.launch {
            delay(2800)
            _uiState.update { it.copy(statusBannerMessage = null) }
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val mediaRepository: MediaRepository,
        private val capabilitiesManager: CameraCapabilitiesManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CameraViewModel(settingsRepository, mediaRepository, capabilitiesManager) as T
        }
    }
}
