package com.example.feature.camera

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BurstMode
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.GridOff
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.ScreenLockRotation
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.R
import com.example.core.ai.LiveEnhanceController
import com.example.core.camera.CameraCapabilitiesManager
import com.example.core.camera.CameraEngine
import com.example.core.camera.HorizonLockSurfaceProcessor
import com.example.core.camera.LivePhotoClipEncoder
import com.example.core.camera.MotionPhotoWriter
import com.example.core.image.EditorPreset
import com.example.core.image.PhotoEditParams
import com.example.core.image.PhotoEditorEngine
import com.example.core.sensors.HorizonSensorManager
import com.example.domain.model.CameraErrorState
import com.example.domain.model.CaptureMode
import com.example.domain.model.CaptureTimer
import com.example.domain.model.FlashMode
import com.example.domain.model.GridMode
import com.example.domain.model.LensStop
import com.example.domain.model.TorchState
import com.example.domain.model.ZoomKind
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HudScrim
import com.example.ui.theme.OledBlack
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.StatusAlert
import com.example.ui.theme.TechnicalSlate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun CameraViewfinderScreen(
    uiState: CameraUiState,
    cameraEngine: CameraEngine,
    horizonSensorManager: HorizonSensorManager,
    liveEnhanceController: LiveEnhanceController,
    viewModel: CameraViewModel,
    volumeShutterSignal: Int,
    onOpenSettings: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenAiCoach: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    // Zero-copy SurfaceView PERFORMANCE mode for flagship 60fps viewfinder smoothness
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
    }

    var previewWidthPx by remember { mutableFloatStateOf(1f) }
    var previewHeightPx by remember { mutableFloatStateOf(1f) }
    var wasLevel by remember { mutableStateOf(false) }

    // On-demand RECORD_AUDIO permission launcher (never requested upfront on cold start)
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.setVideoAudioEnabled(granted)
        if (!granted) {
            viewModel.showBanner("Recording video without microphone audio.")
        }
    }

    fun fireSinglePhoto() {
        viewModel.onPhotoCaptureStarted()
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        val activeLut = if (uiState.captureMode == CaptureMode.PRO) uiState.selectedLutPreset else EditorPreset.ORIGINAL
        cameraEngine.capturePhoto(
            requestedFormat = uiState.manualControls.captureFormat,
            onSaved = { res ->
                if (activeLut != EditorPreset.ORIGINAL) {
                    scope.launch {
                        val graded = PhotoEditorEngine.saveEditedCopy(
                            context = context,
                            sourceUri = res.uri,
                            params = PhotoEditParams(
                                preset = activeLut,
                                brightness = activeLut.brightness,
                                contrast = activeLut.contrast,
                                saturation = activeLut.saturation,
                                warmth = activeLut.warmth,
                                vignette = activeLut.vignette
                            )
                        )
                        if (graded != null) {
                            viewModel.onPhotoSaved(
                                res.copy(
                                    uri = graded.uri,
                                    displayName = graded.displayName,
                                    mimeType = "image/jpeg",
                                    formatLabel = "LUT ${activeLut.label.uppercase(java.util.Locale.US)}"
                                )
                            )
                        } else {
                            viewModel.onPhotoSaved(res)
                        }
                    }
                } else {
                    viewModel.onPhotoSaved(res)
                }
            },
            onError = { err -> viewModel.onPhotoCaptureError(err) }
        )
    }

    fun fireBurstPhotos(count: Int = 5) {
        if (uiState.isCapturing) return
        scope.launch {
            for (i in 1..count) {
                viewModel.onBurstProgress(i - 1, count)
                viewModel.onPhotoCaptureStarted()
                cameraEngine.capturePhoto(
                    requestedFormat = uiState.manualControls.captureFormat,
                    onSaved = { res -> viewModel.onPhotoSaved(res, showToast = false) },
                    onError = { err -> viewModel.onPhotoCaptureError(err) }
                )
                delay(260)
            }
            viewModel.onBurstProgress(count, count)
        }
    }

    fun triggerLivePhotoCapture() {
        if (uiState.isCapturing || uiState.isEncodingLivePhoto) return
        val capturedRoll = if (uiState.horizonReading.isAvailable) uiState.horizonReading.rollDegrees else null
        viewModel.onPhotoCaptureStarted()
        viewModel.setEncodingLivePhoto(true)
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        viewModel.showBanner("Capturing Live Photo (holding ~1.5s post-shutter)…")

        var savedStill: com.example.core.camera.CapturedPhotoResult? = null
        var clipFrames: List<com.example.core.camera.LivePhotoFrame>? = null

        fun tryFinalize() {
            val still = savedStill ?: return
            val frames = clipFrames ?: return
            scope.launch {
                val encoded = LivePhotoClipEncoder.encodeToTempMp4(context, frames)
                if (encoded == null) {
                    viewModel.onLivePhotoSaved(
                        stillResult = still,
                        clipUri = null,
                        clipDurationMs = 0L,
                        rollDegrees = capturedRoll
                    )
                    return@launch
                }
                val (tempMp4, durationMs) = encoded
                try {
                    val motionSaved = MotionPhotoWriter.saveMotionPhotoToDevice(
                        context = context,
                        stillUri = still.uri,
                        mp4File = tempMp4,
                        durationMs = durationMs,
                        baseDisplayName = still.displayName,
                        // Always save single-file Motion Photo 1.0 (MVIMG_*.jpg) directly in DCIM/BBAIC
                        preferHeic = false
                    )
                    if (motionSaved != null) {
                        viewModel.onLivePhotoSaved(
                            stillResult = still.copy(uri = motionSaved.stillUri),
                            clipUri = motionSaved.sidecarClipUri,
                            clipDurationMs = motionSaved.durationMs,
                            rollDegrees = capturedRoll,
                            formatLabel = motionSaved.formatLabel,
                            mimeType = motionSaved.mimeType,
                            displayNameOverride = motionSaved.displayName
                        )
                    } else {
                        viewModel.onLivePhotoSaved(
                            stillResult = still,
                            clipUri = null,
                            clipDurationMs = 0L,
                            rollDegrees = capturedRoll
                        )
                    }
                } finally {
                    runCatching { tempMp4.delete() }
                }
            }
        }

        cameraEngine.triggerLivePhotoWindow(postDurationMs = 1500L) { frames ->
            clipFrames = frames
            tryFinalize()
        }

        cameraEngine.capturePhoto(
            requestedFormat = uiState.manualControls.captureFormat,
            onSaved = { res ->
                savedStill = res
                tryFinalize()
            },
            onError = { err ->
                viewModel.setEncodingLivePhoto(false)
                viewModel.onPhotoCaptureError(err)
            }
        )
    }

    fun triggerPrimaryShutter() {
        when (uiState.captureMode) {
            CaptureMode.VIDEO -> {
                if (uiState.isRecordingVideo) {
                    cameraEngine.stopRecordingIfActive()
                    view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                } else {
                    val hasAudio = uiState.videoAudioEnabled && ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    cameraEngine.startVideoRecording(
                        withAudio = hasAudio,
                        onStarted = {
                            viewModel.onVideoRecordingStarted()
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        },
                        onFinalized = { uri, name, dur, err ->
                            viewModel.onVideoRecordingFinalized(uri, name, dur, err)
                        }
                    )
                }
            }
            CaptureMode.LIVE -> {
                viewModel.triggerTimerThenAction { triggerLivePhotoCapture() }
            }
            CaptureMode.PHOTO, CaptureMode.PRO -> {
                if (!uiState.isCapturing) {
                    viewModel.triggerTimerThenAction { fireSinglePhoto() }
                }
            }
        }
    }

    // Volume button shutter trigger
    LaunchedEffect(volumeShutterSignal) {
        if (volumeShutterSignal > 0 && uiState.volumeShutterEnabled) {
            triggerPrimaryShutter()
        }
    }

    // Bind/rebind CameraX session cleanly across mode / lens / video profile changes
    val needProAnalysis = uiState.captureMode == CaptureMode.PRO &&
        (uiState.manualControls.showHistogram || uiState.manualControls.showFocusPeaking)

    val activeVideoQuality = if (uiState.captureMode == CaptureMode.VIDEO) uiState.videoQuality else null
    val activeVideoFps = if (uiState.captureMode == CaptureMode.VIDEO) uiState.videoFps else null
    val activeVideoEis = if (uiState.captureMode == CaptureMode.VIDEO) uiState.videoEisEnabled else false
    val activeHorizonLock = if (uiState.captureMode == CaptureMode.VIDEO) uiState.videoHorizonLockEnabled else false

    LaunchedEffect(
        uiState.captureMode,
        uiState.lensFacing,
        uiState.performanceProfile,
        activeVideoQuality,
        activeVideoFps,
        activeVideoEis,
        activeHorizonLock,
        needProAnalysis,
        lifecycleOwner
    ) {
        runCatching {
            cameraEngine.bindSession(
                lifecycleOwner = lifecycleOwner,
                previewView = previewView,
                mode = uiState.captureMode,
                lensFacing = uiState.lensFacing,
                performanceProfile = uiState.performanceProfile,
                flashMode = uiState.flashMode,
                captureFormat = uiState.manualControls.captureFormat,
                videoQuality = uiState.videoQuality,
                videoFps = uiState.videoFps,
                videoEisEnabled = uiState.videoEisEnabled,
                videoHorizonLockEnabled = uiState.videoHorizonLockEnabled,
                enableProAnalysis = needProAnalysis,
                computeHistogram = { uiState.manualControls.showHistogram },
                computePeaking = { uiState.manualControls.showFocusPeaking },
                onProFrame = { frame -> viewModel.onProFrameAnalyzed(frame) },
                onLiveBufferUpdated = { count, span -> viewModel.onLiveBufferUpdated(count, span) },
                onHorizonLockError = { err -> viewModel.onHorizonLockFailed(err) },
                onZoomChanged = { minR, maxR, curR, linear ->
                    viewModel.onZoomStateObserved(minR, maxR, curR, linear)
                },
                onTorchChanged = { isOn -> viewModel.onTorchObserved(isOn) }
            )
        }.onSuccess { info ->
            viewModel.onCameraBound(info)
            if (uiState.captureMode == CaptureMode.PRO) {
                cameraEngine.applyManualControls(uiState.manualControls)
            }
        }.onFailure { err ->
            viewModel.onCameraBindFailed(err.message ?: "Unable to bind camera session.")
        }
    }

    // Sync live flash changes into bound ImageCapture
    LaunchedEffect(uiState.flashMode) {
        cameraEngine.updateFlashMode(uiState.flashMode)
    }

    // Sync live Pro manual control changes via Camera2 interop
    LaunchedEffect(uiState.captureMode, uiState.manualControls) {
        if (uiState.captureMode == CaptureMode.PRO) {
            cameraEngine.applyManualControls(uiState.manualControls)
        } else {
            cameraEngine.clearManualControls()
        }
    }

    DisposableEffect(Unit) {
        onDispose { cameraEngine.unbind() }
    }

    // Real sensor horizon level stream (runs at 60 Hz when Horizon Lock video stabilization is active)
    LaunchedEffect(uiState.showHorizonLevel, uiState.videoHorizonLockEnabled, uiState.captureMode, uiState.performanceProfile) {
        val needSensor = uiState.showHorizonLevel || (uiState.captureMode == CaptureMode.VIDEO && uiState.videoHorizonLockEnabled)
        if (!needSensor) return@LaunchedEffect
        val highRate = uiState.captureMode == CaptureMode.VIDEO && uiState.videoHorizonLockEnabled
        horizonSensorManager.readings(uiState.performanceProfile, highRateForHorizonLock = highRate).collect { reading ->
            if (highRate) {
                cameraEngine.updateHorizonLockRoll(reading.rollDegrees)
            }
            if (uiState.showHorizonLevel && reading.isLevel && !wasLevel) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            wasLevel = reading.isLevel
            viewModel.onHorizonReading(reading)
        }
    }

    // Opt-in Live Groq AI Camera Enhance loop (throttled & EXIF-stripped via HTTPS proxy)
    LaunchedEffect(
        uiState.liveEnhance.isActive,
        uiState.groqProxyBaseUrl,
        uiState.primaryVisionModelId,
        uiState.performanceProfile
    ) {
        if (!uiState.liveEnhance.isActive) return@LaunchedEffect
        val intervalMs = liveEnhanceController.intervalMsFor(uiState.performanceProfile)
        while (uiState.liveEnhance.isActive) {
            val frame = captureSmoothPreviewBitmap(previewView)
            if (frame != null) {
                viewModel.onLiveEnhanceRequestStarted()
                val res = liveEnhanceController.analyzeLiveBitmap(
                    bitmap = frame,
                    proxyBaseUrl = uiState.groqProxyBaseUrl,
                    modelId = uiState.primaryVisionModelId,
                    consentGranted = !uiState.aiUploadConsentRequired || uiState.liveEnhanceConsentGrantedForSession
                )
                runCatching { frame.recycle() }
                viewModel.onLiveEnhanceResult(res)
            }
            delay(intervalMs)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
    ) {
        // Full-bleed live preview + overlays
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged {
                    previewWidthPx = it.width.toFloat().coerceAtLeast(1f)
                    previewHeightPx = it.height.toFloat().coerceAtLeast(1f)
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val nx = offset.x / previewWidthPx
                        val ny = offset.y / previewHeightPx
                        viewModel.onTapFocusStarted(nx, ny)
                        cameraEngine.triggerTapToFocus(previewView, offset.x, offset.y) { ok ->
                            viewModel.onTapFocusFinished(ok)
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoomChange, _ ->
                        if (kotlin.math.abs(zoomChange - 1f) > 0.005f) {
                            val target = (uiState.zoomState.currentRatio * zoomChange)
                                .coerceIn(uiState.zoomState.minRatio, uiState.zoomState.maxRatio)
                            cameraEngine.setZoomRatio(target)
                        }
                    }
                }
        ) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )

            // Subtle live LUT preview tint in PRO mode (SurfaceView cannot use Compose ColorFilter)
            if (uiState.captureMode == CaptureMode.PRO && uiState.selectedLutPreset != EditorPreset.ORIGINAL) {
                LutPreviewTintOverlay(preset = uiState.selectedLutPreset)
            }

            // Focus peaking overlay (Pro mode only)
            if (uiState.captureMode == CaptureMode.PRO && uiState.manualControls.showFocusPeaking) {
                FocusPeakingOverlay(frame = uiState.proAnalysisFrame)
            }

            ViewfinderGridOverlay(gridMode = uiState.gridMode)

            if (uiState.showHorizonLevel) {
                HorizonLevelOverlay(
                    reading = uiState.horizonReading,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            if (uiState.captureMode == CaptureMode.VIDEO && uiState.videoHorizonLockEnabled) {
                HorizonLockGuideOverlay(
                    rollDegrees = uiState.horizonReading.rollDegrees,
                    modifier = Modifier.fillMaxSize()
                )
            }

            uiState.focusReticle?.let { reticle ->
                FocusReticleOverlay(
                    reticle = reticle,
                    containerWidthPx = previewWidthPx,
                    containerHeightPx = previewHeightPx
                )
            }

            // Crisp shutter blink feedback on real photo capture
            if (uiState.shutterFlashVisible) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(OledBlack.copy(alpha = 0.62f))
                )
            }

            // Live Countdown Overlay
            if (uiState.countdownSeconds > 0) {
                Text(
                    text = uiState.countdownSeconds.toString(),
                    style = MaterialTheme.typography.displaySmall,
                    color = AmberGold,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            if (uiState.errorState != CameraErrorState.NONE) {
                Surface(
                    color = CharcoalSurface.copy(alpha = 0.94f),
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, StatusAlert.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Camera Preview Unavailable", style = MaterialTheme.typography.titleMedium, color = StatusAlert)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = uiState.errorMessage ?: "Verify this device exposes an accessible Camera2 sensor.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Top HUD Utility Bar with clear LVL + Horizontal Orientation Lock controls
        TopUtilityBar(
            uiState = uiState,
            onFlashOrTorchClick = {
                if (uiState.captureMode == CaptureMode.VIDEO) {
                    val next = uiState.torchState != TorchState.ON
                    val applied = cameraEngine.setTorchEnabled(next)
                    if (applied == TorchState.ON || applied == TorchState.OFF) {
                        viewModel.onTorchObserved(applied == TorchState.ON)
                    }
                } else {
                    viewModel.onCycleFlash()
                }
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            },
            onCycleTimer = { viewModel.onCycleTimer() },
            onCycleGrid = { viewModel.onCycleGrid() },
            onToggleHorizon = { viewModel.onToggleHorizon() },
            onToggleOrientationLock = { viewModel.onToggleOrientationLock() },
            onOpenAiCoach = onOpenAiCoach,
            onOpenSettings = onOpenSettings,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        )

        // Video recording timer pill + Pro live histogram + status toast
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 66.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (uiState.captureMode == CaptureMode.PRO) {
                ProTelemetryStrip(
                    manual = uiState.manualControls,
                    exposureInfo = uiState.exposureInfo,
                    zoomState = uiState.zoomState,
                    activeLut = uiState.selectedLutPreset
                )
            }
            if (uiState.isRecordingVideo) {
                RecordingTimerPill(elapsedSeconds = uiState.recordingElapsedSeconds)
            }
            if (uiState.captureMode == CaptureMode.VIDEO && uiState.videoHorizonLockEnabled) {
                val cropFactor = HorizonLockSurfaceProcessor.computeHorizonZoomFactor(uiState.horizonReading.rollDegrees)
                Surface(
                    color = HudScrim,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, AmberGold),
                    modifier = Modifier.testTag("hlock_active_pill")
                ) {
                    Text(
                        text = String.format(java.util.Locale.US, "H-LOCK · %.1f° · %.2f×", kotlin.math.abs(uiState.horizonReading.rollDegrees), cropFactor),
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            if (uiState.liveEnhance.isActive) {
                LiveEnhanceHudCard(
                    snapshot = uiState.liveEnhance,
                    onApplySuggested = { suggested -> viewModel.applyAiSuggestedSettings(suggested) },
                    onClose = { viewModel.onToggleLiveEnhance() }
                )
            }
            if (uiState.captureMode == CaptureMode.LIVE) {
                Surface(
                    color = HudScrim,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.7f)),
                    modifier = Modifier.testTag("live_buffer_pill")
                ) {
                    val label = if (uiState.isEncodingLivePhoto) {
                        "LIVE · ENCODING MP4…"
                    } else {
                        String.format(
                            java.util.Locale.US,
                            "● LIVE · %d frames (%.1fs buf)",
                            uiState.liveBufferFrameCount,
                            uiState.liveBufferSpanMs / 1000f
                        )
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            uiState.burstProgressText?.let { burst ->
                Surface(color = HudScrim, shape = RoundedCornerShape(999.dp)) {
                    Text(
                        text = burst,
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            uiState.statusBannerMessage?.let { msg ->
                Surface(
                    color = CharcoalSurface.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = OpticalWhite,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Pro mode luminance Histogram (top-left below HUD bar)
        if (uiState.captureMode == CaptureMode.PRO && uiState.manualControls.showHistogram) {
            HistogramOverlay(
                bins = uiState.proAnalysisFrame.histogramBins,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 12.dp, top = 72.dp)
            )
        }

        // EV Exposure Compensation Bias Bar
        if (uiState.exposureInfo.isSupported && uiState.captureMode != CaptureMode.VIDEO) {
            ExposureBiasBar(
                exposureInfo = uiState.exposureInfo,
                onChangeIndex = { newIdx ->
                    viewModel.onExposureIndexChanged(newIdx)
                    cameraEngine.setExposureCompensationIndex(newIdx)
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp)
            )
        }

        // Bottom Control Deck
        BottomControlDeck(
            uiState = uiState,
            onSelectMode = { viewModel.onModeSelected(it) },
            onSelectLensStop = { stop ->
                cameraEngine.setZoomRatio(stop.targetZoomRatio)
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            },
            onLinearZoomChange = { cameraEngine.setLinearZoom(it) },
            onToggleZoomSlider = { viewModel.onToggleZoomSlider() },
            onShutterClick = { triggerPrimaryShutter() },
            onBurstClick = { fireBurstPhotos(5) },
            onOpenGallery = onOpenGallery,
            onOpenCapabilities = { viewModel.setCapabilitiesSheetOpen(true) },
            onFlipLens = {
                viewModel.onFlipLens()
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            },
            onToggleVideoAudio = {
                if (uiState.videoAudioEnabled) {
                    viewModel.setVideoAudioEnabled(false)
                } else {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        viewModel.setVideoAudioEnabled(true)
                    } else {
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            },
            viewModel = viewModel,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        )
    }

    if (uiState.showLiveEnhanceConsentDialog) {
        LiveEnhanceConsentDialog(
            modelId = uiState.primaryVisionModelId,
            onConfirm = { viewModel.confirmLiveEnhanceConsent() },
            onDismiss = { viewModel.dismissLiveEnhanceConsent() }
        )
    }

    if (uiState.isCapabilitiesSheetOpen) {
        CapabilitiesBottomSheet(
            capabilities = uiState.capabilities,
            selectedCameraId = uiState.selectedCapabilityCameraId,
            onSelectCamera = { viewModel.selectCapabilityCamera(it) },
            onDismiss = { viewModel.setCapabilitiesSheetOpen(false) }
        )
    }
}

@Composable
private fun TopUtilityBar(
    uiState: CameraUiState,
    onFlashOrTorchClick: () -> Unit,
    onCycleTimer: () -> Unit,
    onCycleGrid: () -> Unit,
    onToggleHorizon: () -> Unit,
    onToggleOrientationLock: () -> Unit,
    onOpenAiCoach: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudScrim,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.85f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Flash (AUTO/ON/OFF in Photo/Pro) or Torch (OFF/ON in Video), strictly hardware-gated
            IconButton(
                onClick = onFlashOrTorchClick,
                enabled = uiState.hasFlashUnit,
                modifier = Modifier.testTag("flash_toggle_button")
            ) {
                val icon = if (uiState.captureMode == CaptureMode.VIDEO) {
                    if (uiState.torchState == TorchState.ON) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff
                } else {
                    when (uiState.flashMode) {
                        FlashMode.OFF -> Icons.Outlined.FlashOff
                        FlashMode.AUTO -> Icons.Outlined.FlashAuto
                        FlashMode.ON -> Icons.Outlined.FlashOn
                    }
                }
                val isLit = if (uiState.captureMode == CaptureMode.VIDEO) {
                    uiState.torchState == TorchState.ON
                } else {
                    uiState.flashMode != FlashMode.OFF
                }
                Icon(
                    imageVector = icon,
                    contentDescription = stringResource(R.string.cd_flash_toggle),
                    tint = if (!uiState.hasFlashUnit) TechnicalSlate.copy(alpha = 0.4f)
                    else if (isLit) AmberGold else OpticalWhite,
                    modifier = Modifier.size(21.dp)
                )
            }

            if (uiState.captureMode != CaptureMode.VIDEO) {
                IconButton(
                    onClick = onCycleTimer,
                    modifier = Modifier.testTag("timer_toggle_button")
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Outlined.Timer,
                            contentDescription = stringResource(R.string.cd_timer_toggle),
                            tint = if (uiState.captureTimer == CaptureTimer.OFF) TechnicalSlate else AmberGold,
                            modifier = Modifier.size(18.dp)
                        )
                        if (uiState.captureTimer != CaptureTimer.OFF) {
                            Text(
                                text = uiState.captureTimer.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberGold
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = onCycleGrid,
                modifier = Modifier.testTag("grid_toggle_button")
            ) {
                Icon(
                    imageVector = if (uiState.gridMode == GridMode.OFF) Icons.Outlined.GridOff else Icons.Outlined.GridOn,
                    contentDescription = stringResource(R.string.cd_grid_toggle),
                    tint = if (uiState.gridMode == GridMode.OFF) TechnicalSlate else AmberGold,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Explicitly labeled LVL Horizon alignment toggle
            Surface(
                color = if (uiState.showHorizonLevel) AmberGold.copy(alpha = 0.2f) else CharcoalSurface.copy(alpha = 0.6f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, if (uiState.showHorizonLevel) AmberGold else HairlineBorder),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onToggleHorizon)
                    .testTag("horizon_toggle_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Straighten,
                        contentDescription = stringResource(R.string.cd_horizon_toggle),
                        tint = if (uiState.showHorizonLevel) AmberGold else TechnicalSlate,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "LVL",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.showHorizonLevel) AmberGold else TechnicalSlate
                    )
                }
            }

            // Quick Horizontal / UI Orientation Lock toggle (Function A)
            IconButton(
                onClick = onToggleOrientationLock,
                modifier = Modifier.testTag("orientation_lock_button")
            ) {
                Icon(
                    imageVector = if (uiState.uiOrientationLocked) Icons.Outlined.ScreenLockRotation else Icons.Outlined.ScreenRotation,
                    contentDescription = stringResource(R.string.cd_orientation_lock),
                    tint = if (uiState.uiOrientationLocked) AmberGold else TechnicalSlate,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Phase 6–7 AI Photographer quick trigger
            IconButton(
                onClick = onOpenAiCoach,
                modifier = Modifier.testTag("ai_coach_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = stringResource(R.string.cd_ai_coach),
                    tint = AmberGold,
                    modifier = Modifier.size(20.dp)
                )
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("settings_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.cd_settings),
                    tint = OpticalWhite,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}

@Composable
private fun ExposureBiasBar(
    exposureInfo: com.example.domain.model.ExposureInfo,
    onChangeIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudScrim,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("EV", style = MaterialTheme.typography.labelSmall, color = AmberGold)
            TextButton(
                onClick = { onChangeIndex(exposureInfo.index + 1) },
                enabled = exposureInfo.index < exposureInfo.maxIndex,
                modifier = Modifier.size(48.dp)
            ) {
                Text("+", color = OpticalWhite, style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = String.format(java.util.Locale.US, "%+.1f", exposureInfo.currentEv),
                style = MaterialTheme.typography.labelSmall,
                color = OpticalWhite
            )
            TextButton(
                onClick = { onChangeIndex(exposureInfo.index - 1) },
                enabled = exposureInfo.index > exposureInfo.minIndex,
                modifier = Modifier.size(48.dp)
            ) {
                Text("−", color = OpticalWhite, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun BottomControlDeck(
    uiState: CameraUiState,
    onSelectMode: (CaptureMode) -> Unit,
    onSelectLensStop: (LensStop) -> Unit,
    onLinearZoomChange: (Float) -> Unit,
    onToggleZoomSlider: () -> Unit,
    onShutterClick: () -> Unit,
    onBurstClick: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onFlipLens: () -> Unit,
    onToggleVideoAudio: () -> Unit,
    viewModel: CameraViewModel,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(OledBlack.copy(alpha = 0.9f))
            .navigationBarsPadding()
            .padding(top = 8.dp, bottom = 12.dp, start = 12.dp, end = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Pro Controls Panel (Phase 3) + Live LUT Strip
        AnimatedVisibility(visible = uiState.captureMode == CaptureMode.PRO) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LutFilterStrip(
                    selectedPreset = uiState.selectedLutPreset,
                    onSelectPreset = { viewModel.selectLutPreset(it) }
                )
                ProControlsPanel(
                    manual = uiState.manualControls,
                    activeCap = uiState.capabilities?.activeCamera,
                    minFocusDistance = uiState.minFocusDistanceDiopters,
                    onIsoChange = { auto, iso -> viewModel.updateIso(auto, iso) },
                    onShutterChange = { auto, ns -> viewModel.updateShutter(auto, ns) },
                    onFocusChange = { auto, d -> viewModel.updateFocus(auto, d) },
                    onWhiteBalanceChange = { viewModel.updateWhiteBalance(it) },
                    onFormatChange = { viewModel.selectCaptureFormat(it) },
                    onToggleHistogram = { viewModel.toggleHistogram() },
                    onToggleFocusPeaking = { viewModel.toggleFocusPeaking() }
                )
            }
        }

        // Video Controls Strip (Phase 4)
        AnimatedVisibility(visible = uiState.captureMode == CaptureMode.VIDEO) {
            VideoControlsStrip(
                selectedQuality = uiState.videoQuality,
                supportedQualities = uiState.supportedVideoQualities,
                selectedFps = uiState.videoFps,
                supportedFps = uiState.supportedVideoFps,
                eisEnabled = uiState.videoEisEnabled,
                horizonLockEnabled = uiState.videoHorizonLockEnabled,
                audioEnabled = uiState.videoAudioEnabled,
                storageEstimate = uiState.storageEstimate,
                isRecording = uiState.isRecordingVideo,
                onSelectQuality = { viewModel.selectVideoQuality(it) },
                onSelectFps = { viewModel.selectVideoFps(it) },
                onToggleEis = { viewModel.toggleVideoEis() },
                onToggleHorizonLock = { viewModel.toggleVideoHorizonLock() },
                onToggleAudio = onToggleVideoAudio
            )
        }

        // Expandable zoom slider
        AnimatedVisibility(
            visible = uiState.isZoomSliderExpanded && uiState.zoomState.maxRatio > uiState.zoomState.minRatio,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${CameraCapabilitiesManager.formatZoom(uiState.zoomState.currentRatio)}×",
                    style = MaterialTheme.typography.labelMedium,
                    color = AmberGold,
                    modifier = Modifier.width(46.dp)
                )
                Slider(
                    value = uiState.zoomState.linearZoom,
                    onValueChange = onLinearZoomChange,
                    colors = SliderDefaults.colors(
                        thumbColor = AmberGold,
                        activeTrackColor = AmberGold,
                        inactiveTrackColor = HairlineBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("zoom_slider")
                )
                Text(
                    text = zoomKindBadge(uiState.zoomState.activeKind),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (uiState.zoomState.activeKind == ZoomKind.DIGITAL) TechnicalSlate else AmberGold,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
        }

        // Lens stops + Inspector + Zoom slider toggle
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            uiState.lensStops.forEach { stop ->
                val isSelected = kotlin.math.abs(uiState.zoomState.currentRatio - stop.targetZoomRatio) <= 0.08f
                Surface(
                    color = if (isSelected) AmberGold.copy(alpha = 0.2f) else HudScrim,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, if (isSelected) AmberGold else HairlineBorder),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { onSelectLensStop(stop) }
                        .testTag("lens_stop_${stop.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stop.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) AmberGold else OpticalWhite,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                        Text(
                            text = zoomKindBadge(stop.kind),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (stop.kind == ZoomKind.DIGITAL) TechnicalSlate else AmberGold.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            if (uiState.zoomState.maxRatio > uiState.zoomState.minRatio) {
                IconButton(
                    onClick = onToggleZoomSlider,
                    modifier = Modifier.testTag("zoom_slider_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = "Toggle zoom slider",
                        tint = if (uiState.isZoomSliderExpanded) AmberGold else TechnicalSlate,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            // AI LIVE Enhance quick pill (opt-in Groq Vision viewfinder coach)
            Surface(
                onClick = { viewModel.onToggleLiveEnhance() },
                color = if (uiState.liveEnhance.isActive) AmberGold else HudScrim,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, if (uiState.liveEnhance.isActive) AmberGold else HairlineBorder),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("ai_live_enhance_toggle")
            ) {
                Text(
                    text = if (uiState.liveEnhance.isActive) "AI ON" else "AI LIVE",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (uiState.liveEnhance.isActive) OledBlack else AmberGold,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }

            IconButton(
                onClick = onOpenCapabilities,
                modifier = Modifier.testTag("capabilities_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = stringResource(R.string.cd_capabilities),
                    tint = TechnicalSlate,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // Mode selector rail: PHOTO | PRO | VIDEO
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CaptureMode.entries.forEach { mode ->
                val active = uiState.captureMode == mode
                Text(
                    text = mode.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) AmberGold else TechnicalSlate,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(enabled = !uiState.isRecordingVideo) { onSelectMode(mode) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("mode_${mode.name.lowercase()}")
                )
            }
        }

        // Primary Shutter Row: Gallery Thumbnail | Shutter / Record | Burst & Flip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Gallery thumbnail button
            Surface(
                color = CharcoalSurface,
                shape = CircleShape,
                border = BorderStroke(1.5.dp, if (uiState.latestCapturedItem != null) AmberGold.copy(alpha = 0.7f) else HairlineBorder),
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenGallery)
                    .testTag("gallery_button")
            ) {
                val latest = uiState.latestCapturedItem
                if (latest != null) {
                    AsyncImage(
                        model = Uri.parse(latest.uriString),
                        contentDescription = stringResource(R.string.cd_gallery),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = stringResource(R.string.cd_gallery),
                            tint = OpticalWhite,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            // Center Real Shutter / Record Button
            val isVideo = uiState.captureMode == CaptureMode.VIDEO
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .border(3.dp, if (isVideo) OpticalWhite else AmberGold, CircleShape)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(if (isVideo) StatusAlert.copy(alpha = 0.25f) else CharcoalSurface)
                    .clickable(onClick = onShutterClick)
                    .testTag("shutter_button")
            ) {
                if (isVideo) {
                    Box(
                        modifier = Modifier
                            .size(if (uiState.isRecordingVideo) 24.dp else 52.dp)
                            .clip(if (uiState.isRecordingVideo) RoundedCornerShape(6.dp) else CircleShape)
                            .background(StatusAlert)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(OpticalWhite)
                    )
                }
            }

            // Right slot: Flip camera (plus Burst button in Photo/Pro)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (uiState.captureMode == CaptureMode.PHOTO || uiState.captureMode == CaptureMode.PRO) {
                    IconButton(
                        onClick = onBurstClick,
                        enabled = !uiState.isCapturing,
                        modifier = Modifier.testTag("burst_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BurstMode,
                            contentDescription = stringResource(R.string.cd_burst_photo),
                            tint = AmberGold,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Surface(
                    color = CharcoalSurface,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !uiState.isRecordingVideo, onClick = onFlipLens)
                        .testTag("flip_camera_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Cameraswitch,
                            contentDescription = stringResource(R.string.cd_flip_camera),
                            tint = OpticalWhite,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun zoomKindBadge(kind: ZoomKind): String = when (kind) {
    ZoomKind.OPTICAL -> stringResource(R.string.zoom_kind_optical)
    ZoomKind.DIGITAL -> stringResource(R.string.zoom_kind_digital)
    ZoomKind.PHYSICAL_SWITCH -> stringResource(R.string.zoom_kind_physical)
}
