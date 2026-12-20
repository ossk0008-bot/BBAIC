package com.example

import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.example.core.ai.GroqAIService
import com.example.core.camera.BoundCameraInfo
import com.example.core.camera.CameraCapabilitiesManager
import com.example.core.camera.StorageEstimator
import com.example.core.security.ExifStripper
import com.example.core.security.ProxyUrlValidation
import com.example.core.security.SanitizedImageResult
import com.example.core.security.UnauthenticatedTokenProvider
import com.example.core.security.UrlSecurityValidator
import com.example.data.local.MediaItemEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.CaptureMode
import com.example.domain.model.CaptureTimer
import com.example.domain.model.ExposureInfo
import com.example.domain.model.FlashMode
import com.example.domain.model.GalleryFilter
import com.example.domain.model.GridMode
import com.example.domain.model.GroqModelDefaults
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.domain.model.PerformanceProfile
import com.example.domain.model.ProxyHealthResult
import com.example.domain.model.TorchState
import com.example.domain.model.VideoQualityOption
import com.example.domain.model.ZoomKind
import com.example.domain.model.ZoomStateInfo
import com.example.feature.camera.CameraViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36]) // Keep pinned to 36 for Robolectric 4.16.1
class BbaicPhaseOneTest {

    private class FakeSettingsRepository : SettingsRepository {
        private val flow = MutableStateFlow(AppSettings())
        override val settings: Flow<AppSettings> = flow

        override suspend fun updatePerformanceProfile(profile: PerformanceProfile) {
            flow.value = flow.value.copy(performanceProfile = profile)
        }

        override suspend fun updateGridMode(gridMode: GridMode) {
            flow.value = flow.value.copy(gridMode = gridMode)
        }

        override suspend fun updateShowHorizonLevel(show: Boolean) {
            flow.value = flow.value.copy(showHorizonLevel = show)
        }

        override suspend fun updateUiOrientationLocked(locked: Boolean) {
            flow.value = flow.value.copy(uiOrientationLocked = locked)
        }

        override suspend fun updateVolumeShutterEnabled(enabled: Boolean) {
            flow.value = flow.value.copy(volumeShutterEnabled = enabled)
        }

        override suspend fun updateGroqProxyConfig(
            proxyBaseUrl: String,
            primaryModelId: String,
            optionalTextModelId: String,
            consentRequired: Boolean
        ) {
            flow.value = flow.value.copy(
                groqProxyBaseUrl = proxyBaseUrl,
                primaryVisionTextModelId = primaryModelId,
                optionalTextModelId = optionalTextModelId,
                aiUploadConsentRequired = consentRequired
            )
        }
    }

    private class FakeMediaRepository : MediaRepository {
        private val items = MutableStateFlow<List<MediaItemModel>>(emptyList())
        override val allItems: Flow<List<MediaItemModel>> = items
        override val latestItem: Flow<MediaItemModel?> = items.map { it.firstOrNull() }

        override suspend fun insertCapturedItem(entity: MediaItemEntity): Long {
            val id = (items.value.size + 1).toLong()
            items.value = listOf(entity.copy(id = id).toDomain()) + items.value
            return id
        }

        override suspend fun toggleFavorite(item: MediaItemModel) {
            items.value = items.value.map {
                if (it.id == item.id) it.copy(isFavorite = !it.isFavorite) else it
            }
        }

        override suspend fun deleteItem(item: MediaItemModel) {
            items.value = items.value.filterNot { it.id == item.id }
        }
    }

    @Test
    fun `app identity matches BBAIC and Bibek Bikash AI Camera`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("BBAIC", context.getString(R.string.app_name))
        assertEquals("Bibek Bikash AI Camera", context.getString(R.string.app_subtitle))
    }

    @Test
    fun `groq model defaults exclude shut-down qwen3-32b and use qwen3_8-27b`() {
        assertEquals("qwen/qwen3.8-27b", GroqModelDefaults.INITIAL_VISION_AND_TEXT_MODEL)
        assertEquals("openai/gpt-oss-120b", GroqModelDefaults.OPTIONAL_TEXT_MODEL)
        assertNotEquals("qwen/qwen3-32b", GroqModelDefaults.INITIAL_VISION_AND_TEXT_MODEL)
        assertNotEquals("qwen/qwen3-32b", GroqModelDefaults.OPTIONAL_TEXT_MODEL)
    }

    @Test
    fun `HEIF decode requires API 28 plus codec and encode requires API 29 plus codec`() {
        val api27 = CameraCapabilitiesManager.evaluateFormatSupport(
            apiLevel = Build.VERSION_CODES.O_MR1,
            jpegSupported = true,
            rawDngSupported = false,
            heifDecodeCodecPresent = true,
            heifEncodeCodecPresent = true
        )
        assertTrue(api27.jpegSupported)
        assertFalse(api27.heifDecodeSupported)
        assertFalse(api27.heifEncodeSupported)

        val api28 = CameraCapabilitiesManager.evaluateFormatSupport(
            apiLevel = Build.VERSION_CODES.P,
            jpegSupported = true,
            rawDngSupported = false,
            heifDecodeCodecPresent = true,
            heifEncodeCodecPresent = true
        )
        assertTrue(api28.heifDecodeSupported)
        assertFalse(api28.heifEncodeSupported)

        val api29NoCodec = CameraCapabilitiesManager.evaluateFormatSupport(
            apiLevel = Build.VERSION_CODES.Q,
            jpegSupported = true,
            rawDngSupported = true,
            heifDecodeCodecPresent = true,
            heifEncodeCodecPresent = false
        )
        assertTrue(api29NoCodec.heifDecodeSupported)
        assertFalse(api29NoCodec.heifEncodeSupported)

        val api29Full = CameraCapabilitiesManager.evaluateFormatSupport(
            apiLevel = Build.VERSION_CODES.Q,
            jpegSupported = true,
            rawDngSupported = true,
            heifDecodeCodecPresent = true,
            heifEncodeCodecPresent = true
        )
        assertTrue(api29Full.heifDecodeSupported)
        assertTrue(api29Full.heifEncodeSupported)
    }

    @Test
    fun `zoom taxonomy strictly distinguishes optical digital and physical camera switch`() {
        val stops = listOf(0.5f, 1.0f, 3.0f)
        assertEquals(ZoomKind.OPTICAL, ZoomStateInfo.classifyZoom(1.0f, stops, false))
        assertEquals(ZoomKind.OPTICAL, ZoomStateInfo.classifyZoom(3.0f, stops, false))
        assertEquals(ZoomKind.DIGITAL, ZoomStateInfo.classifyZoom(2.2f, stops, false))
        assertEquals(ZoomKind.PHYSICAL_SWITCH, ZoomStateInfo.classifyZoom(0.5f, stops, true))
    }

    @Test
    fun `url validator enforces HTTPS only and rejects embedded credentials`() {
        assertTrue(UrlSecurityValidator.validateProxyUrl("http://example.com") is ProxyUrlValidation.Invalid)
        assertTrue(UrlSecurityValidator.validateProxyUrl("https://user:pass@example.com") is ProxyUrlValidation.Invalid)
        assertTrue(UrlSecurityValidator.validateProxyUrl("") is ProxyUrlValidation.Invalid)
        val valid = UrlSecurityValidator.validateProxyUrl("https://proxy.bbaic.app")
        assertTrue(valid is ProxyUrlValidation.Valid)
        assertEquals("https://proxy.bbaic.app/", (valid as ProxyUrlValidation.Valid).normalizedUrl)
    }

    @Test
    fun `groq ai service honestly reports unconfigured and rejects cleartext`() = runTest {
        val service = GroqAIService(UnauthenticatedTokenProvider())
        assertTrue(service.checkProxyHealth("", "qwen/qwen3.8-27b", "openai/gpt-oss-120b") is ProxyHealthResult.Unconfigured)
        assertTrue(service.checkProxyHealth("http://insecure.example.com", "qwen/qwen3.8-27b", "openai/gpt-oss-120b") is ProxyHealthResult.CleartextRejected)
    }

    @Test
    fun `exif stripper rejects empty payload and computes safe sample size`() {
        assertTrue(ExifStripper.stripAndDownscaleJpeg(ByteArray(0)) is SanitizedImageResult.Rejected)
        assertTrue(ExifStripper.computeInSampleSize(4000, 3000, 1280) >= 1)
    }

    @Test
    fun `storage estimator computes realistic minutes remaining`() {
        // 48 Mbps 4K UHD = 360 MB/min -> 3,600,000,000 bytes => 10 minutes
        val est = StorageEstimator.estimate(VideoQualityOption.UHD, availableBytesOverride = 3_600_000_000L)
        assertEquals(10, est.estimatedMinutesRemaining)
        assertEquals("3.4 GB", StorageEstimator.formatBytes(est.availableBytes))
    }

    @Test
    fun `camera view model enforces torch and flash unavailable when lens has no flash`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = CameraViewModel(
            FakeSettingsRepository(),
            FakeMediaRepository(),
            CameraCapabilitiesManager(context)
        )
        vm.onCameraBound(
            BoundCameraInfo(
                cameraId = "1",
                hasFlashUnit = false,
                zoomState = ZoomStateInfo(currentRatio = 1f, minRatio = 1f, maxRatio = 4f),
                exposureInfo = ExposureInfo(index = 0, minIndex = -2, maxIndex = 2, stepEv = 0.5f)
            )
        )
        assertEquals(TorchState.UNAVAILABLE, vm.uiState.value.torchState)
        assertEquals(FlashMode.OFF, vm.uiState.value.flashMode)
        vm.onCycleFlash()
        assertEquals(FlashMode.OFF, vm.uiState.value.flashMode)

        // With flash hardware present -> cycles OFF -> AUTO -> ON -> OFF
        vm.onCameraBound(
            BoundCameraInfo(
                cameraId = "0",
                hasFlashUnit = true,
                zoomState = ZoomStateInfo(currentRatio = 1f, minRatio = 1f, maxRatio = 4f),
                exposureInfo = ExposureInfo(index = 0, minIndex = -2, maxIndex = 2, stepEv = 0.5f)
            )
        )
        vm.onCycleFlash()
        assertEquals(FlashMode.AUTO, vm.uiState.value.flashMode)
        vm.onCycleFlash()
        assertEquals(FlashMode.ON, vm.uiState.value.flashMode)
        vm.onCycleFlash()
        assertEquals(FlashMode.OFF, vm.uiState.value.flashMode)
    }

    @Test
    fun `timer and capture mode transitions work cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = CameraViewModel(
            FakeSettingsRepository(),
            FakeMediaRepository(),
            CameraCapabilitiesManager(context)
        )
        assertEquals(CaptureTimer.OFF, vm.uiState.value.captureTimer)
        vm.onCycleTimer()
        assertEquals(CaptureTimer.THREE, vm.uiState.value.captureTimer)
        vm.onCycleTimer()
        assertEquals(CaptureTimer.TEN, vm.uiState.value.captureTimer)

        vm.onModeSelected(CaptureMode.LIVE)
        assertEquals(CaptureMode.LIVE, vm.uiState.value.captureMode)
        vm.onModeSelected(CaptureMode.PRO)
        assertEquals(CaptureMode.PRO, vm.uiState.value.captureMode)
        vm.onModeSelected(CaptureMode.VIDEO)
        assertEquals(CaptureMode.VIDEO, vm.uiState.value.captureMode)
        assertEquals(GalleryFilter.ALL.label, "All")
        assertEquals(GalleryFilter.LIVE_PHOTOS.label, "Live Photos")
        assertEquals(MediaType.VIDEO.name, "VIDEO")
    }

    @Test
    fun `live photo ring buffer trims oldest frames deterministically`() {
        val frames = (1..15).map { i ->
            com.example.core.camera.LivePhotoFrame(ByteArray(4), i * 100L, 480, 360)
        }
        val trimmed = com.example.core.camera.LivePhotoBufferAnalyzer.trimWindow(frames, maxSize = 10)
        assertEquals(10, trimmed.size)
        assertEquals(600L, trimmed.first().timestampMs)
        assertEquals(1500L, trimmed.last().timestampMs)
    }

    @Test
    fun `horizon post processor inscribed crop preserves full size at zero and shrinks when rotated`() {
        val (w0, h0) = com.example.core.image.HorizonPostProcessor.computeInscribedCropSize(1000, 800, 0f)
        assertEquals(1000, w0)
        assertEquals(800, h0)

        val (wRot, hRot) = com.example.core.image.HorizonPostProcessor.computeInscribedCropSize(1000, 800, 5f)
        assertTrue(wRot in 1 until 1000)
        assertTrue(hRot in 1 until 800)
    }

    @Test
    fun `media item entity maps live photo motion clip uri and roll angle`() {
        val entity = MediaItemEntity(
            id = 42L,
            uriString = "content://media/external/images/media/42",
            displayName = "BBAIC_TEST.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.LIVE_PHOTO.name,
            captureFormat = "LIVE",
            width = 1920,
            height = 1080,
            durationMs = 2800L,
            sizeBytes = 0L,
            cameraId = "0",
            iso = null,
            exposureTimeNs = null,
            focalLengthMm = 4.3f,
            isFavorite = false,
            isOwnedByApp = true,
            createdAtMs = 123456L,
            motionClipUriString = "content://media/external/video/media/99",
            capturedRollDegrees = -3.4f
        )
        val model = entity.toDomain()
        assertEquals(MediaType.LIVE_PHOTO, model.mediaType)
        assertEquals("content://media/external/video/media/99", model.motionClipUriString)
        assertEquals(-3.4f, model.capturedRollDegrees)
    }
}
