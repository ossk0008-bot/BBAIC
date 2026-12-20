package com.example.domain.model

/**
 * Centralized Groq model configuration.
 * Note: qwen/qwen3-32b was shut down on July 17, 2026 and is intentionally excluded.
 * All model IDs are configurable and replaceable via Settings and backend environment config.
 */
object GroqModelDefaults {
    const val INITIAL_VISION_AND_TEXT_MODEL = "qwen/qwen3.8-27b"
    const val OPTIONAL_TEXT_MODEL = "openai/gpt-oss-120b"
    const val OFFICIAL_GROQ_BASE_URL = "https://api.groq.com/openai/v1"
}

enum class PerformanceProfile(val label: String) {
    STANDARD("Standard"),
    PRO("Pro")
}

data class AppSettings(
    val performanceProfile: PerformanceProfile = PerformanceProfile.STANDARD,
    val gridMode: GridMode = GridMode.RULE_OF_THIRDS,
    val showHorizonLevel: Boolean = true,
    val uiOrientationLocked: Boolean = false,
    val volumeShutterEnabled: Boolean = true,
    val groqProxyBaseUrl: String = "",
    val primaryVisionTextModelId: String = GroqModelDefaults.INITIAL_VISION_AND_TEXT_MODEL,
    val optionalTextModelId: String = GroqModelDefaults.OPTIONAL_TEXT_MODEL,
    val aiUploadConsentRequired: Boolean = true
)

sealed class ProxyHealthResult {
    data object Idle : ProxyHealthResult()
    data object Checking : ProxyHealthResult()
    data object Unconfigured : ProxyHealthResult()
    data class CleartextRejected(val reason: String) : ProxyHealthResult()
    data class Connected(
        val activePrimaryModel: String,
        val activeFallbackModel: String?,
        val availableModels: List<String>,
        val authMode: String,
        val retentionPolicy: String
    ) : ProxyHealthResult()
    data class Unauthorized(val message: String) : ProxyHealthResult()
    data class RateLimited(val retryAfterSeconds: Int?) : ProxyHealthResult()
    data class ModelUnavailable(val requestedModel: String, val suggestedFallback: String?) : ProxyHealthResult()
    data class Failed(val message: String) : ProxyHealthResult()
}

/**
 * Structured coaching contract reserved for the dedicated future AI Photographer module (Phases 6–7).
 * Recommendations are never auto-applied without explicit user approval.
 */
data class AiSuggestedSettings(
    val iso: Int? = null,
    val shutterSpeedDenom: Int? = null,
    val exposureCompensationEv: Float? = null,
    val whiteBalanceHint: String? = null,
    val focusHint: String? = null
)

data class AiPhotoAnalysis(
    val scene: String,
    val lighting: String,
    val composition: String,
    val subject: String,
    val issues: List<String>,
    val recommendations: List<String>,
    val suggestedSettings: AiSuggestedSettings,
    val modelUsed: String
)

sealed class AiResult<out T> {
    data class Success<T>(val data: T) : AiResult<T>()
    data class Error(val code: String, val safeMessage: String, val retryable: Boolean = false) : AiResult<Nothing>()
}
