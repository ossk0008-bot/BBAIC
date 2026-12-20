package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.ai.GroqAIService
import com.example.core.camera.CameraCapabilitiesManager
import com.example.core.camera.LivePhotoClipEncoder
import com.example.core.image.EditorPreset
import com.example.core.image.PhotoEditParams
import com.example.core.image.PhotoEditorEngine
import com.example.core.security.UnauthenticatedTokenProvider
import com.example.data.local.MediaItemEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AiResult
import com.example.domain.model.AiSuggestedSettings
import com.example.domain.model.AppSettings
import com.example.domain.model.CaptureMode
import com.example.domain.model.ExposureInfo
import com.example.domain.model.GridMode
import com.example.domain.model.MediaItemModel
import com.example.domain.model.PerformanceProfile
import com.example.domain.model.WhiteBalancePreset
import com.example.domain.model.ZoomStateInfo
import com.example.core.camera.BoundCameraInfo
import com.example.feature.camera.CameraViewModel
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36]) // Pinned to 36 for Robolectric 4.16.1
class BbaicPhaseSixToEightTest {

    private class FakeSettingsRepo : SettingsRepository {
        private val flow = MutableStateFlow(AppSettings())
        override val settings: Flow<AppSettings> = flow
        override suspend fun updatePerformanceProfile(profile: PerformanceProfile) {}
        override suspend fun updateGridMode(gridMode: GridMode) {}
        override suspend fun updateShowHorizonLevel(show: Boolean) {}
        override suspend fun updateUiOrientationLocked(locked: Boolean) {}
        override suspend fun updateVolumeShutterEnabled(enabled: Boolean) {}
        override suspend fun updateGroqProxyConfig(proxyBaseUrl: String, primaryModelId: String, optionalTextModelId: String, consentRequired: Boolean) {}
    }

    private class FakeMediaRepo : MediaRepository {
        private val items = MutableStateFlow<List<MediaItemModel>>(emptyList())
        override val allItems: Flow<List<MediaItemModel>> = items
        override val latestItem: Flow<MediaItemModel?> = items.map { it.firstOrNull() }
        override suspend fun insertCapturedItem(entity: MediaItemEntity): Long = 1L
        override suspend fun toggleFavorite(item: MediaItemModel) {}
        override suspend fun deleteItem(item: MediaItemModel) {}
    }

    @Test
    fun `live photo encoder aligns dimensions to multiples of 16`() {
        assertEquals(480, LivePhotoClipEncoder.alignTo16(480))
        assertEquals(352, LivePhotoClipEncoder.alignTo16(358))
        assertEquals(160, LivePhotoClipEncoder.alignTo16(50))
        assertEquals(640, LivePhotoClipEncoder.alignTo16(1080))
        assertEquals(0, LivePhotoClipEncoder.alignTo16(427) % 16)
    }

    @Test
    fun `live photo encoder rejects empty or tiny invalid mp4 files`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val empty = File.createTempFile("empty_live_", ".mp4", context.cacheDir)
        try {
            assertFalse(LivePhotoClipEncoder.isPlayableMp4(empty))
            empty.writeBytes(ByteArray(32) { 0 })
            assertFalse(LivePhotoClipEncoder.isPlayableMp4(empty))
        } finally {
            empty.delete()
        }
    }

    @Test
    fun `live photo argb to yuv420 packs exact buffer size for both nv12 and i420`() {
        val width = 16
        val height = 16
        val pixels = IntArray(width * height) { 0xFFFFFFFF.toInt() }
        val nv12 = ByteArray(width * height * 3 / 2)
        val i420 = ByteArray(width * height * 3 / 2)

        LivePhotoClipEncoder.encodeArgbToYuv420(pixels, nv12, width, height, semiPlanarNv12 = true)
        LivePhotoClipEncoder.encodeArgbToYuv420(pixels, i420, width, height, semiPlanarNv12 = false)

        // Studio-swing white Y value should be ~235
        assertEquals(235, nv12[0].toInt() and 0xFF)
        assertEquals(235, i420[0].toInt() and 0xFF)
    }

    @Test
    fun `groq ai service enforces consent and rejects retired qwen3-32b model`() = runTest {
        val service = GroqAIService(UnauthenticatedTokenProvider())
        val noConsent = service.analyzePhoto(
            rawBaseUrl = "https://proxy.bbaic.app",
            modelId = "qwen/qwen3.8-27b",
            rawJpegBytes = byteArrayOf(1, 2, 3),
            userFocusPrompt = "test",
            userConsentGranted = false
        )
        assertTrue(noConsent is AiResult.Error)
        assertEquals("consent_required", (noConsent as AiResult.Error).code)

        val retired = service.analyzePhoto(
            rawBaseUrl = "https://proxy.bbaic.app",
            modelId = "qwen/qwen3-32b",
            rawJpegBytes = byteArrayOf(1, 2, 3),
            userFocusPrompt = "test",
            userConsentGranted = true
        )
        assertTrue(retired is AiResult.Error)
        assertEquals("model_retired", (retired as AiResult.Error).code)

        val unconfigured = service.analyzePhoto(
            rawBaseUrl = "",
            modelId = "qwen/qwen3.8-27b",
            rawJpegBytes = byteArrayOf(1, 2, 3),
            userFocusPrompt = "test",
            userConsentGranted = true
        )
        assertTrue(unconfigured is AiResult.Error)
        assertEquals("proxy_unconfigured", (unconfigured as AiResult.Error).code)
    }

    @Test
    fun `groq ai parser extracts structured coaching json and rejects malformed text`() {
        val sample = """
            ```json
            {
              "scene": "Sunset coastline",
              "lighting": "Warm low-angle golden hour",
              "composition": "Horizon aligns near upper third",
              "subject": "Silhouetted lighthouse",
              "issues": ["Highlights slightly clipped"],
              "recommendations": ["Lower EV by -0.3"],
              "suggestedSettings": {
                "iso": 200,
                "shutterSpeedDenom": 500,
                "exposureCompensationEv": -0.3,
                "whiteBalanceHint": "DAYLIGHT",
                "focusHint": "Lock focus on lighthouse"
              }
            }
            ```
        """.trimIndent()

        val parsed = GroqAIService.parseAnalysisJson(sample, "qwen/qwen3.8-27b")
        assertNotNull(parsed)
        assertEquals("Sunset coastline", parsed!!.scene)
        assertEquals(200, parsed.suggestedSettings.iso)
        assertEquals(500, parsed.suggestedSettings.shutterSpeedDenom)
        assertEquals("DAYLIGHT", parsed.suggestedSettings.whiteBalanceHint)
        assertEquals("qwen/qwen3.8-27b", parsed.modelUsed)

        assertNull(GroqAIService.parseAnalysisJson("not valid json at all", "qwen/qwen3.8-27b"))
    }

    @Test
    fun `camera view model applies ai suggested settings only when invoked`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = CameraViewModel(FakeSettingsRepo(), FakeMediaRepo(), CameraCapabilitiesManager(context))
        vm.onCameraBound(
            BoundCameraInfo(
                cameraId = "0",
                hasFlashUnit = true,
                zoomState = ZoomStateInfo(1f, 1f, 4f),
                exposureInfo = ExposureInfo(index = 0, minIndex = -4, maxIndex = 4, stepEv = 0.5f)
            )
        )
        vm.applyAiSuggestedSettings(
            AiSuggestedSettings(
                iso = 400,
                shutterSpeedDenom = 250,
                exposureCompensationEv = -1.0f,
                whiteBalanceHint = "CLOUDY"
            )
        )
        assertEquals(CaptureMode.PRO, vm.uiState.value.captureMode)
        assertFalse(vm.uiState.value.manualControls.isoAuto)
        assertFalse(vm.uiState.value.manualControls.shutterAuto)
        assertEquals(WhiteBalancePreset.CLOUDY, vm.uiState.value.manualControls.whiteBalance)
        assertEquals(-2, vm.uiState.value.exposureInfo.index)
    }

    @Test
    fun `photo editor params identify neutral state and build valid color matrix`() {
        val neutral = PhotoEditParams()
        assertTrue(neutral.isIdentity)

        val matrix = PhotoEditorEngine.buildColorMatrixValues(neutral)
        assertEquals(20, matrix.size)
        assertEquals(1f, matrix[0], 0.001f)
        assertEquals(1f, matrix[6], 0.001f)
        assertEquals(1f, matrix[12], 0.001f)

        val noir = PhotoEditParams(
            preset = EditorPreset.NOIR,
            contrast = EditorPreset.NOIR.contrast,
            saturation = EditorPreset.NOIR.saturation
        )
        assertFalse(noir.isIdentity)
        val noirMatrix = PhotoEditorEngine.buildColorMatrixValues(noir)
        assertEquals(20, noirMatrix.size)
    }
}
