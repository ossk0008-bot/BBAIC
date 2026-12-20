package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.di.AppContainer
import com.example.domain.model.MediaType
import com.example.feature.ai.AiPhotographerScreen
import com.example.feature.ai.AiPhotographerViewModel
import com.example.feature.camera.CameraViewModel
import com.example.feature.camera.CameraViewfinderScreen
import com.example.feature.camera.PermissionGateScreen
import com.example.feature.editor.PhotoEditorScreen
import com.example.feature.editor.PhotoEditorViewModel
import com.example.feature.gallery.GalleryScreen
import com.example.feature.gallery.GalleryViewModel
import com.example.feature.settings.SettingsScreen
import com.example.feature.settings.SettingsViewModel
import com.example.ui.theme.BbaicTheme

private enum class AppDestination {
    CAMERA,
    GALLERY,
    SETTINGS,
    AI_COACH,
    EDITOR
}

class MainActivity : ComponentActivity() {

    private lateinit var container: AppContainer
    private val volumeShutterCounter = mutableIntStateOf(0)
    private var currentDestination: AppDestination = AppDestination.CAMERA

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (currentDestination == AppDestination.CAMERA &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)
        ) {
            volumeShutterCounter.intValue += 1
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        if (::container.isInitialized) {
            container.cameraEngine.release()
        }
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container = AppContainer(applicationContext)
        enableEdgeToEdge()

        setContent {
            BbaicTheme {
                var hasCameraPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                    )
                }
                var attemptedPermission by remember { mutableStateOf(false) }
                var destination by remember { mutableStateOf(AppDestination.CAMERA) }
                var previousDestination by remember { mutableStateOf(AppDestination.CAMERA) }
                currentDestination = destination

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    attemptedPermission = true
                    hasCameraPermission = granted
                }

                val cameraViewModel: CameraViewModel = viewModel(
                    factory = CameraViewModel.Factory(
                        settingsRepository = container.settingsRepository,
                        mediaRepository = container.mediaRepository,
                        capabilitiesManager = container.capabilitiesManager
                    )
                )
                val galleryViewModel: GalleryViewModel = viewModel(
                    factory = GalleryViewModel.Factory(container.mediaRepository)
                )
                val settingsViewModel: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.Factory(
                        settingsRepository = container.settingsRepository,
                        groqAIService = container.groqAIService
                    )
                )
                val aiViewModel: AiPhotographerViewModel = viewModel(
                    factory = AiPhotographerViewModel.Factory(
                        settingsRepository = container.settingsRepository,
                        groqAIService = container.groqAIService
                    )
                )
                val editorViewModel: PhotoEditorViewModel = viewModel(
                    factory = PhotoEditorViewModel.Factory(container.mediaRepository)
                )

                val cameraUiState by cameraViewModel.uiState.collectAsStateWithLifecycle()
                val galleryUiState by galleryViewModel.uiState.collectAsStateWithLifecycle()
                val settingsUiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
                val aiUiState by aiViewModel.uiState.collectAsStateWithLifecycle()
                val editorUiState by editorViewModel.uiState.collectAsStateWithLifecycle()

                // Function A: Lock UI in the current orientation only (never force-rotate the whole UI horizontal).
                // H-LOCK video horizon stabilization operates purely inside the camera frame via OpenGL ES 2.0.
                LaunchedEffect(cameraUiState.uiOrientationLocked) {
                    requestedOrientation = if (cameraUiState.uiOrientationLocked) {
                        ActivityInfo.SCREEN_ORIENTATION_LOCKED
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                }

                when (destination) {
                    AppDestination.SETTINGS -> {
                        SettingsScreen(
                            uiState = settingsUiState,
                            viewModel = settingsViewModel,
                            onBack = { destination = previousDestination.takeIf { it != AppDestination.SETTINGS } ?: AppDestination.CAMERA }
                        )
                    }
                    AppDestination.AI_COACH -> {
                        AiPhotographerScreen(
                            uiState = aiUiState,
                            viewModel = aiViewModel,
                            onApplySuggestedSettings = { suggested ->
                                cameraViewModel.applyAiSuggestedSettings(suggested)
                                destination = AppDestination.CAMERA
                            },
                            onOpenSettings = {
                                previousDestination = AppDestination.AI_COACH
                                destination = AppDestination.SETTINGS
                            },
                            onBack = { destination = previousDestination.takeIf { it != AppDestination.AI_COACH } ?: AppDestination.CAMERA }
                        )
                    }
                    AppDestination.EDITOR -> {
                        PhotoEditorScreen(
                            uiState = editorUiState,
                            viewModel = editorViewModel,
                            onSavedCopy = { _ ->
                                destination = AppDestination.GALLERY
                            },
                            onBack = { destination = AppDestination.GALLERY }
                        )
                    }
                    AppDestination.GALLERY -> {
                        GalleryScreen(
                            uiState = galleryUiState,
                            viewModel = galleryViewModel,
                            onOpenEditor = { item ->
                                editorViewModel.openItem(item)
                                destination = AppDestination.EDITOR
                            },
                            onAnalyzeWithAi = { item ->
                                aiViewModel.setTargetPhoto(item.uriString, item.displayName)
                                previousDestination = AppDestination.GALLERY
                                destination = AppDestination.AI_COACH
                            },
                            onBack = { destination = AppDestination.CAMERA }
                        )
                    }
                    AppDestination.CAMERA -> {
                        if (!hasCameraPermission) {
                            val permanentlyDenied = attemptedPermission &&
                                !ActivityCompat.shouldShowRequestPermissionRationale(
                                    this,
                                    Manifest.permission.CAMERA
                                )
                            PermissionGateScreen(
                                isPermanentlyDenied = permanentlyDenied,
                                hasAttemptedRequest = attemptedPermission,
                                onRequestPermission = {
                                    permissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                                onOpenSettings = {
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", packageName, null)
                                    )
                                    startActivity(intent)
                                }
                            )
                        } else {
                            CameraViewfinderScreen(
                                uiState = cameraUiState,
                                cameraEngine = container.cameraEngine,
                                horizonSensorManager = container.horizonSensorManager,
                                liveEnhanceController = container.liveEnhanceController,
                                viewModel = cameraViewModel,
                                volumeShutterSignal = volumeShutterCounter.intValue,
                                onOpenSettings = {
                                    previousDestination = AppDestination.CAMERA
                                    destination = AppDestination.SETTINGS
                                },
                                onOpenGallery = { destination = AppDestination.GALLERY },
                                onOpenAiCoach = {
                                    val latest = cameraUiState.latestCapturedItem
                                    if (latest != null && latest.mediaType != MediaType.VIDEO) {
                                        aiViewModel.setTargetPhoto(latest.uriString, latest.displayName)
                                    }
                                    previousDestination = AppDestination.CAMERA
                                    destination = AppDestination.AI_COACH
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
