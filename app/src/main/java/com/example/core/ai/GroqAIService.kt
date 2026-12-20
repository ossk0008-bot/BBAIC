package com.example.core.ai

import android.util.Base64
import com.example.core.security.AuthTokenProvider
import com.example.core.security.ExifStripper
import com.example.core.security.ProxyUrlValidation
import com.example.core.security.SanitizedImageResult
import com.example.core.security.UrlSecurityValidator
import com.example.domain.model.AiPhotoAnalysis
import com.example.domain.model.AiResult
import com.example.domain.model.AiSuggestedSettings
import com.example.domain.model.GroqModelDefaults
import com.example.domain.model.ProxyHealthResult
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

/**
 * Client-side service talking strictly to the authenticated BBAIC HTTPS backend proxy.
 * Zero mock responses: every state reflects real HTTP / network / validation results.
 */
class GroqAIService(
    private val authTokenProvider: AuthTokenProvider,
    private val okHttpClient: OkHttpClient = defaultClient()
) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    suspend fun checkProxyHealth(
        rawBaseUrl: String,
        primaryModelId: String,
        optionalTextModelId: String
    ): ProxyHealthResult = withContext(Dispatchers.IO) {
        if (rawBaseUrl.isBlank()) {
            return@withContext ProxyHealthResult.Unconfigured
        }

        val normalizedUrl = when (val v = UrlSecurityValidator.validateProxyUrl(rawBaseUrl)) {
            is ProxyUrlValidation.Invalid -> return@withContext ProxyHealthResult.CleartextRejected(v.reason)
            is ProxyUrlValidation.Valid -> v.normalizedUrl
        }

        val api = buildApi(normalizedUrl)
        val jwt = authTokenProvider.getBearerJwt()?.takeIf { it.isNotBlank() }?.let { "Bearer $it" }
        val integrity = authTokenProvider.getPlayIntegrityToken()?.takeIf { it.isNotBlank() }

        try {
            val response = api.getModelsStatus(
                primaryModel = primaryModelId.trim(),
                optionalTextModel = optionalTextModelId.trim(),
                bearerAuth = jwt,
                integrityToken = integrity
            )

            when {
                response.isSuccessful -> {
                    val body = response.body()
                        ?: return@withContext ProxyHealthResult.Failed("Proxy returned an empty response body.")
                    if (!body.requestedAvailable) {
                        ProxyHealthResult.ModelUnavailable(
                            requestedModel = primaryModelId,
                            suggestedFallback = body.activeFallbackModel
                        )
                    } else {
                        ProxyHealthResult.Connected(
                            activePrimaryModel = body.activePrimaryModel,
                            activeFallbackModel = body.activeFallbackModel,
                            availableModels = body.availableModels,
                            authMode = body.authMode,
                            retentionPolicy = body.retentionPolicy
                        )
                    }
                }
                response.code() == 401 || response.code() == 403 -> {
                    ProxyHealthResult.Unauthorized(
                        "Proxy requires valid JWT/OIDC user auth or Play Integrity verification (HTTP ${response.code()})."
                    )
                }
                response.code() == 429 -> {
                    val retryAfter = response.headers()["Retry-After"]?.toIntOrNull()
                    ProxyHealthResult.RateLimited(retryAfter)
                }
                else -> ProxyHealthResult.Failed("Proxy returned HTTP ${response.code()}.")
            }
        } catch (_: SocketTimeoutException) {
            ProxyHealthResult.Failed("Connection timed out while contacting proxy.")
        } catch (e: IOException) {
            ProxyHealthResult.Failed("Network unreachable: ${e.message ?: "connection failed"}")
        } catch (e: Exception) {
            ProxyHealthResult.Failed("Unexpected proxy error: ${e.message ?: "invalid response"}")
        }
    }

    /**
     * Opt-in AI Photographer vision analysis:
     * 1. Enforces explicit user consent before any upload.
     * 2. Validates HTTPS-only proxy URL.
     * 3. Strips ALL EXIF metadata & downscales client-side via ExifStripper.
     * 4. Blocks shut-down qwen/qwen3-32b model ID.
     * 5. Returns structured AiPhotoAnalysis or honest typed AiResult.Error (zero mocks).
     */
    suspend fun analyzePhoto(
        rawBaseUrl: String,
        modelId: String,
        rawJpegBytes: ByteArray,
        userFocusPrompt: String,
        userConsentGranted: Boolean
    ): AiResult<AiPhotoAnalysis> = withContext(Dispatchers.IO) {
        if (!userConsentGranted) {
            return@withContext AiResult.Error(
                code = "consent_required",
                safeMessage = "Explicit consent is required before uploading any photo for AI analysis."
            )
        }
        if (rawBaseUrl.isBlank()) {
            return@withContext AiResult.Error(
                code = "proxy_unconfigured",
                safeMessage = "No HTTPS Groq proxy endpoint is configured yet. Add your proxy URL in Settings."
            )
        }
        val normalizedUrl = when (val v = UrlSecurityValidator.validateProxyUrl(rawBaseUrl)) {
            is ProxyUrlValidation.Invalid -> return@withContext AiResult.Error(
                code = "invalid_url",
                safeMessage = v.reason
            )
            is ProxyUrlValidation.Valid -> v.normalizedUrl
        }

        val sanitizedModel = modelId.trim().ifBlank { GroqModelDefaults.INITIAL_VISION_AND_TEXT_MODEL }
        if (sanitizedModel.equals("qwen/qwen3-32b", ignoreCase = true)) {
            return@withContext AiResult.Error(
                code = "model_retired",
                safeMessage = "qwen/qwen3-32b is retired. Select qwen/qwen3.8-27b in Settings."
            )
        }

        val sanitizedBytes = when (val stripped = ExifStripper.stripAndDownscaleJpeg(rawJpegBytes)) {
            is SanitizedImageResult.Rejected -> return@withContext AiResult.Error(
                code = "image_rejected",
                safeMessage = stripped.reason
            )
            is SanitizedImageResult.Success -> stripped.jpegBytes
        }

        val base64 = Base64.encodeToString(sanitizedBytes, Base64.NO_WRAP)
        val prompt = buildStructuredPrompt(userFocusPrompt)

        val api = buildApi(normalizedUrl)
        val jwt = authTokenProvider.getBearerJwt()?.takeIf { it.isNotBlank() }?.let { "Bearer $it" }
        val integrity = authTokenProvider.getPlayIntegrityToken()?.takeIf { it.isNotBlank() }

        try {
            val response = api.analyzePhoto(
                request = ProxyAnalyzeRequest(
                    imageBase64 = base64,
                    prompt = prompt,
                    modelId = sanitizedModel,
                    userConsentGranted = true
                ),
                bearerAuth = jwt,
                integrityToken = integrity
            )
            when {
                response.isSuccessful -> {
                    val body = response.body()
                        ?: return@withContext AiResult.Error("empty_response", "Proxy returned an empty response.")
                    val rawJson = body.analysis
                        ?: return@withContext AiResult.Error("empty_analysis", "AI model returned no analysis text.")
                    val parsed = parseAnalysisJson(
                        rawJson = rawJson,
                        modelUsed = body.modelUsed.ifBlank { sanitizedModel }
                    )
                    if (parsed != null) {
                        AiResult.Success(parsed)
                    } else {
                        AiResult.Error("parse_error", "Unable to parse structured AI coaching response.")
                    }
                }
                response.code() == 401 || response.code() == 403 -> AiResult.Error(
                    code = "unauthorized",
                    safeMessage = "Proxy authentication required (JWT/OIDC or Play Integrity, HTTP ${response.code()})."
                )
                response.code() == 413 -> AiResult.Error(
                    code = "payload_too_large",
                    safeMessage = "Photo exceeded the proxy's image size limit (HTTP 413)."
                )
                response.code() == 429 -> AiResult.Error(
                    code = "rate_limited",
                    safeMessage = "AI rate limit reached. Wait a moment and try again.",
                    retryable = true
                )
                else -> AiResult.Error(
                    code = "http_${response.code()}",
                    safeMessage = "Proxy returned HTTP ${response.code()}. Check server logs and GROQ_API_KEY configuration.",
                    retryable = response.code() >= 500
                )
            }
        } catch (_: SocketTimeoutException) {
            AiResult.Error("timeout", "AI analysis timed out. Check your connection.", retryable = true)
        } catch (e: IOException) {
            AiResult.Error("network_error", "Network unreachable: ${e.message ?: "offline"}", retryable = true)
        } catch (e: Exception) {
            AiResult.Error("unexpected", "Analysis failed: ${e.message ?: "unknown error"}")
        }
    }

    private fun buildApi(normalizedUrl: String): GroqProxyApi = Retrofit.Builder()
        .baseUrl(normalizedUrl)
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GroqProxyApi::class.java)

    companion object {
        internal fun buildStructuredPrompt(userFocus: String): String {
            val focus = userFocus.trim().take(240)
            val focusLine = if (focus.isNotEmpty()) "User goal: $focus\n" else ""
            return """
                $focusLine
                You are an expert mobile photography coach. Analyze this image and respond ONLY with a JSON object matching this exact schema:
                {
                  "scene": "concise scene description",
                  "lighting": "lighting quality and direction",
                  "composition": "framing and rule-of-thirds notes",
                  "subject": "primary subject assessment",
                  "issues": ["up to 4 concrete visual issues"],
                  "recommendations": ["up to 5 actionable shooting improvements"],
                  "suggestedSettings": {
                    "iso": 100,
                    "shutterSpeedDenom": 250,
                    "exposureCompensationEv": -0.3,
                    "whiteBalanceHint": "DAYLIGHT",
                    "focusHint": "Focus on foreground subject"
                  }
                }
                Allowed whiteBalanceHint values: AUTO, DAYLIGHT, CLOUDY, INCANDESCENT, FLUORESCENT.
            """.trimIndent()
        }

        internal fun parseAnalysisJson(rawJson: String, modelUsed: String): AiPhotoAnalysis? {
            return runCatching {
                val cleaned = rawJson
                    .trim()
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()
                val startIdx = cleaned.indexOf('{')
                val endIdx = cleaned.lastIndexOf('}')
                if (startIdx < 0 || endIdx <= startIdx) return null
                val obj = JSONObject(cleaned.substring(startIdx, endIdx + 1))
                val settingsObj = obj.optJSONObject("suggestedSettings")

                val iso = settingsObj?.optInt("iso", -1)?.takeIf { it in 50..12800 }
                val shutterDenom = settingsObj?.optInt("shutterSpeedDenom", -1)?.takeIf { it in 1..8000 }
                val ev = if (settingsObj != null && settingsObj.has("exposureCompensationEv") && !settingsObj.isNull("exposureCompensationEv")) {
                    settingsObj.optDouble("exposureCompensationEv", 0.0).toFloat().coerceIn(-3f, 3f)
                } else null

                AiPhotoAnalysis(
                    scene = obj.optString("scene", "Unclassified scene").ifBlank { "Unclassified scene" },
                    lighting = obj.optString("lighting", "Mixed ambient lighting").ifBlank { "Mixed ambient lighting" },
                    composition = obj.optString("composition", "Standard framing").ifBlank { "Standard framing" },
                    subject = obj.optString("subject", "General subject").ifBlank { "General subject" },
                    issues = readStringList(obj.optJSONArray("issues")),
                    recommendations = readStringList(obj.optJSONArray("recommendations")),
                    suggestedSettings = AiSuggestedSettings(
                        iso = iso,
                        shutterSpeedDenom = shutterDenom,
                        exposureCompensationEv = ev,
                        whiteBalanceHint = settingsObj?.optString("whiteBalanceHint", "")?.takeIf { it.isNotBlank() },
                        focusHint = settingsObj?.optString("focusHint", "")?.takeIf { it.isNotBlank() }
                    ),
                    modelUsed = modelUsed
                )
            }.getOrNull()
        }

        private fun readStringList(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotEmpty()) out.add(item)
            }
            return out
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}
