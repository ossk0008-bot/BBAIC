package com.example

import android.graphics.Bitmap
import com.example.core.ai.GroqAIService
import com.example.core.ai.LiveEnhanceController
import com.example.core.camera.HorizonLockSurfaceProcessor
import com.example.core.camera.MotionPhotoWriter
import com.example.core.security.UnauthenticatedTokenProvider
import com.example.core.sensors.HorizonSensorManager
import com.example.domain.model.AiPhotoAnalysis
import com.example.domain.model.AiResult
import com.example.domain.model.AiSuggestedSettings
import com.example.domain.model.PerformanceProfile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36]) // Pinned to 36 for Robolectric 4.16.1
class BbaicMotionAndHorizonTest {

    @Test
    fun `motion photo xmp contains motion photo 1_0 container directory and micro video offset`() {
        val xmp = MotionPhotoWriter.buildMotionPhotoXmp(
            primaryMimeType = "image/jpeg",
            videoLengthBytes = 123_456L,
            presentationTimestampUs = 750_000L
        )
        assertTrue(xmp.contains("""GCamera:MotionPhoto="1""""))
        assertTrue(xmp.contains("""GCamera:MotionPhotoVersion="1""""))
        assertTrue(xmp.contains("""GCamera:MotionPhotoPresentationTimestampUs="750000""""))
        assertTrue(xmp.contains("""GCamera:MicroVideoOffset="123456""""))
        assertTrue(xmp.contains("<Container:Directory>"))
        assertTrue(xmp.contains("""Item:Semantic="Primary""""))
        assertTrue(xmp.contains("""Item:Semantic="MotionPhoto""""))
        assertTrue(xmp.contains("""Item:Length="123456""""))
    }

    @Test
    fun `assemble jpeg motion photo injects app1 xmp after soi and preserves embedded mp4 length`() {
        // Minimal valid JPEG SOI + fake payload + EOI
        val fakeJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xDB.toByte(), 0x00, 0x02,
            0xFF.toByte(), 0xD9.toByte()
        )
        val fakeMp4 = ByteArray(2048) { idx -> (idx % 127).toByte() }

        val combined = MotionPhotoWriter.assembleJpegMotionPhoto(
            jpegBytes = fakeJpeg,
            mp4Bytes = fakeMp4,
            presentationTimestampUs = 500_000L
        )
        assertNotNull(combined)
        val bytes = combined!!

        // Must start with JPEG SOI (FF D8) immediately followed by APP1 marker (FF E1)
        assertEquals(0xFF.toByte(), bytes[0])
        assertEquals(0xD8.toByte(), bytes[1])
        assertEquals(0xFF.toByte(), bytes[2])
        assertEquals(0xE1.toByte(), bytes[3])

        // Must recover exact embedded MP4 byte length and exact tail bytes
        val parsedLen = MotionPhotoWriter.parseEmbeddedMp4Length(bytes)
        assertEquals(fakeMp4.size.toLong(), parsedLen)
        val extractedTail = bytes.copyOfRange(bytes.size - fakeMp4.size, bytes.size)
        assertArrayEquals(fakeMp4, extractedTail)
    }

    @Test
    fun `assemble jpeg motion photo rejects non-jpeg input or empty mp4`() {
        val notJpeg = byteArrayOf(0x00, 0x01, 0x02, 0x03)
        val mp4 = ByteArray(1024) { 1 }
        assertNull(MotionPhotoWriter.assembleJpegMotionPhoto(notJpeg, mp4, 0L))

        val validJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        assertNull(MotionPhotoWriter.assembleJpegMotionPhoto(validJpeg, ByteArray(0), 0L))
    }

    @Test
    fun `horizon lock zoom factor is 1x at level and grows cleanly for tilted frames`() {
        val levelZoom = HorizonLockSurfaceProcessor.computeHorizonZoomFactor(0f, 16f / 9f)
        assertEquals(1f, levelZoom, 0.001f)

        val zoom15 = HorizonLockSurfaceProcessor.computeHorizonZoomFactor(15f, 16f / 9f)
        val zoom30 = HorizonLockSurfaceProcessor.computeHorizonZoomFactor(30f, 16f / 9f)
        assertTrue("15° zoom should exceed 1.2x, was $zoom15", zoom15 > 1.2f)
        assertTrue("30° zoom should exceed 15° zoom", zoom30 > zoom15)
        assertTrue("Zoom must remain bounded <= 2.0x", zoom30 <= 2.0f)
    }

    @Test
    fun `shortest angle delta wraps smoothly across plus and minus 180 degrees`() {
        assertEquals(2f, HorizonSensorManager.shortestAngleDelta(179f, -179f), 0.001f)
        assertEquals(-2f, HorizonSensorManager.shortestAngleDelta(-179f, 179f), 0.001f)
        assertEquals(10f, HorizonSensorManager.shortestAngleDelta(-5f, 5f), 0.001f)
        assertEquals(0f, HorizonSensorManager.shortestAngleDelta(0f, 360f), 0.001f)
    }

    @Test
    fun `live enhance controller enforces consent, proxy config, cadence, and headline formatting`() = runTest {
        val controller = LiveEnhanceController(GroqAIService(UnauthenticatedTokenProvider()))
        assertEquals(8_000L, controller.intervalMsFor(PerformanceProfile.PRO))
        assertEquals(12_000L, controller.intervalMsFor(PerformanceProfile.STANDARD))

        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            val noConsent = controller.analyzeLiveBitmap(
                bitmap = bmp,
                proxyBaseUrl = "https://proxy.bbaic.app",
                modelId = "qwen/qwen3.8-27b",
                consentGranted = false
            )
            assertTrue(noConsent is AiResult.Error)
            assertEquals("consent_required", (noConsent as AiResult.Error).code)

            val noProxy = controller.analyzeLiveBitmap(
                bitmap = bmp,
                proxyBaseUrl = "   ",
                modelId = "qwen/qwen3.8-27b",
                consentGranted = true
            )
            assertTrue(noProxy is AiResult.Error)
            assertEquals("proxy_unconfigured", (noProxy as AiResult.Error).code)
        } finally {
            bmp.recycle()
        }

        val withRec = AiPhotoAnalysis(
            scene = "Night street",
            lighting = "High contrast neon",
            composition = "Leading lines",
            subject = "Crosswalk",
            issues = emptyList(),
            recommendations = listOf("Drop EV by -0.7 to protect neon signs"),
            suggestedSettings = AiSuggestedSettings(exposureCompensationEv = -0.7f),
            modelUsed = "qwen/qwen3.8-27b"
        )
        assertEquals("Drop EV by -0.7 to protect neon signs", LiveEnhanceController.buildHeadlineTip(withRec))

        val noRec = withRec.copy(recommendations = emptyList())
        assertEquals("Night street · High contrast neon", LiveEnhanceController.buildHeadlineTip(noRec))
    }

    @Test
    fun `hasAnyEncoderProfile returns false safely for blank or unavailable camera ids`() {
        assertTrue(!com.example.core.camera.CameraEngine.hasAnyEncoderProfile(""))
        assertTrue(!com.example.core.camera.CameraEngine.hasAnyEncoderProfile("   "))
        assertTrue(!com.example.core.camera.CameraEngine.hasAnyEncoderProfile("nonexistent_cam_id"))
    }

    @Test
    fun `aspect corrected horizon matrix is identity at zero tilt and preserves circle length when rotated`() {
        val identity = FloatArray(16)
        HorizonLockSurfaceProcessor.buildAspectCorrectedHorizonMatrix(
            outMatrix = identity,
            rollDegrees = 0f,
            aspectRatio = 16f / 9f,
            zoomFactor = 1f
        )
        assertEquals(1f, identity[0], 0.001f)
        assertEquals(1f, identity[5], 0.001f)
        assertEquals(0f, identity[1], 0.001f)
        assertEquals(0f, identity[4], 0.001f)

        // Transform two orthogonal unit-circle points in pixel space (1/aspect, 0) and (0, 1)
        // After rotating by 25° with zoom=1.0, both points MUST have exact equal isotropic radius = 1.0!
        val aspect = 16f / 9f
        val rotated = FloatArray(16)
        HorizonLockSurfaceProcessor.buildAspectCorrectedHorizonMatrix(
            outMatrix = rotated,
            rollDegrees = 25f,
            aspectRatio = aspect,
            zoomFactor = 1f
        )
        val p1 = FloatArray(4)
        val p2 = FloatArray(4)
        android.opengl.Matrix.multiplyMV(p1, 0, rotated, 0, floatArrayOf(1f / aspect, 0f, 0f, 1f), 0)
        android.opengl.Matrix.multiplyMV(p2, 0, rotated, 0, floatArrayOf(0f, 1f, 0f, 1f), 0)

        val r1 = kotlin.math.hypot((p1[0] * aspect).toDouble(), p1[1].toDouble()).toFloat()
        val r2 = kotlin.math.hypot((p2[0] * aspect).toDouble(), p2[1].toDouble()).toFloat()
        assertEquals(1f, r1, 0.001f)
        assertEquals(1f, r2, 0.001f)
    }
}
