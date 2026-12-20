package com.example.core.ai

import android.graphics.Bitmap
import com.example.core.security.ExifStripper
import com.example.domain.model.AiPhotoAnalysis
import com.example.domain.model.AiResult
import com.example.domain.model.PerformanceProfile
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LiveEnhanceSnapshot(
    val isActive: Boolean = false,
    val isRequestInFlight: Boolean = false,
    val latestAnalysis: AiPhotoAnalysis? = null,
    val headlineTip: String? = null,
    val statusNote: String? = null,
    val lastUpdatedMs: Long = 0L
)

/**
 * Coordinates the opt-in Live Camera Enhance loop powered by Groq AI via the HTTPS proxy.
 * - Never sends frames without explicit user consent.
 * - Never embeds API keys in the APK.
 * - Strips EXIF metadata and downscales aggressively before upload.
 * - Throttles requests gently (12s Standard / 8s Pro) to keep preview buttery smooth and respect quotas.
 */
class LiveEnhanceController(
    private val groqAIService: GroqAIService
) {
    fun intervalMsFor(profile: PerformanceProfile): Long =
        if (profile == PerformanceProfile.PRO) 8_000L else 12_000L

    suspend fun analyzeLiveBitmap(
        bitmap: Bitmap,
        proxyBaseUrl: String,
        modelId: String,
        consentGranted: Boolean
    ): AiResult<AiPhotoAnalysis> {
        if (!consentGranted) {
            return AiResult.Error("consent_required", "Enable live AI consent before sending preview frames.")
        }
        if (proxyBaseUrl.isBlank()) {
            return AiResult.Error("proxy_unconfigured", "Set your HTTPS Groq proxy URL in Settings to enable Live Enhance.")
        }

        val rawBytes = withContext(Dispatchers.Default) {
            val out = ByteArrayOutputStream(64 * 1024)
            bitmap.compress(Bitmap.CompressFormat.JPEG, 74, out)
            out.toByteArray()
        }

        return groqAIService.analyzePhoto(
            rawBaseUrl = proxyBaseUrl,
            modelId = modelId,
            rawJpegBytes = rawBytes,
            userFocusPrompt = "Live viewfinder enhancement: give a very short scene label, one main issue, and crisp ISO/shutter/EV/WB settings to enhance the shot right now.",
            userConsentGranted = true
        )
    }

    companion object {
        fun buildHeadlineTip(analysis: AiPhotoAnalysis): String {
            val firstRec = analysis.recommendations.firstOrNull()?.take(68)
            return firstRec ?: "${analysis.scene} · ${analysis.lighting}".take(68)
        }
    }
}
