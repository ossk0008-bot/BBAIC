package com.example.core.ai

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query

@JsonClass(generateAdapter = true)
data class ProxyModelsStatusResponse(
    @Json(name = "activePrimaryModel") val activePrimaryModel: String,
    @Json(name = "activeFallbackModel") val activeFallbackModel: String? = null,
    @Json(name = "availableModels") val availableModels: List<String> = emptyList(),
    @Json(name = "requestedAvailable") val requestedAvailable: Boolean = true,
    @Json(name = "authMode") val authMode: String = "jwt_or_integrity",
    @Json(name = "retentionPolicy") val retentionPolicy: String = "zero_retention_in_memory"
)

@JsonClass(generateAdapter = true)
data class ProxyAnalyzeRequest(
    @Json(name = "imageBase64") val imageBase64: String,
    @Json(name = "prompt") val prompt: String,
    @Json(name = "modelId") val modelId: String? = null,
    @Json(name = "userConsentGranted") val userConsentGranted: Boolean
)

@JsonClass(generateAdapter = true)
data class ProxyAnalyzeResponse(
    @Json(name = "modelUsed") val modelUsed: String = "",
    @Json(name = "fallbackTriggered") val fallbackTriggered: Boolean = false,
    @Json(name = "analysis") val analysis: String? = null
)

/**
 * Retrofit contract for the authenticated BBAIC Backend Proxy.
 * The Android client NEVER calls https://api.groq.com directly and holds NO Groq API key.
 */
interface GroqProxyApi {
    @GET("api/v1/models/status")
    suspend fun getModelsStatus(
        @Query("primaryModel") primaryModel: String,
        @Query("optionalTextModel") optionalTextModel: String,
        @Header("Authorization") bearerAuth: String? = null,
        @Header("X-Play-Integrity-Token") integrityToken: String? = null
    ): Response<ProxyModelsStatusResponse>

    @POST("api/v1/analyze")
    suspend fun analyzePhoto(
        @Body request: ProxyAnalyzeRequest,
        @Header("Authorization") bearerAuth: String? = null,
        @Header("X-Play-Integrity-Token") integrityToken: String? = null
    ): Response<ProxyAnalyzeResponse>
}
