package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppSettings
import com.example.domain.model.GridMode
import com.example.domain.model.GroqModelDefaults
import com.example.domain.model.PerformanceProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.bbaicDataStore: DataStore<Preferences> by preferencesDataStore(name = "bbaic_settings")

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val PERFORMANCE_PROFILE = stringPreferencesKey("performance_profile")
        val GRID_MODE = stringPreferencesKey("grid_mode")
        val SHOW_HORIZON = booleanPreferencesKey("show_horizon_level")
        val UI_ORIENTATION_LOCKED = booleanPreferencesKey("ui_orientation_locked")
        val VOLUME_SHUTTER = booleanPreferencesKey("volume_shutter_enabled")
        val PROXY_BASE_URL = stringPreferencesKey("groq_proxy_base_url")
        val PRIMARY_MODEL_ID = stringPreferencesKey("groq_primary_vision_text_model")
        val OPTIONAL_TEXT_MODEL_ID = stringPreferencesKey("groq_optional_text_model")
        val AI_UPLOAD_CONSENT = booleanPreferencesKey("ai_upload_consent_required")
    }

    val settingsFlow: Flow<AppSettings> = context.bbaicDataStore.data.map { prefs ->
        val profile = prefs[Keys.PERFORMANCE_PROFILE]
            ?.let { runCatching { PerformanceProfile.valueOf(it) }.getOrNull() }
            ?: PerformanceProfile.STANDARD

        val grid = prefs[Keys.GRID_MODE]
            ?.let { runCatching { GridMode.valueOf(it) }.getOrNull() }
            ?: GridMode.RULE_OF_THIRDS

        AppSettings(
            performanceProfile = profile,
            gridMode = grid,
            showHorizonLevel = prefs[Keys.SHOW_HORIZON] ?: true,
            uiOrientationLocked = prefs[Keys.UI_ORIENTATION_LOCKED] ?: false,
            volumeShutterEnabled = prefs[Keys.VOLUME_SHUTTER] ?: true,
            groqProxyBaseUrl = prefs[Keys.PROXY_BASE_URL] ?: "",
            primaryVisionTextModelId = prefs[Keys.PRIMARY_MODEL_ID]
                ?.takeIf { it.isNotBlank() }
                ?: GroqModelDefaults.INITIAL_VISION_AND_TEXT_MODEL,
            optionalTextModelId = prefs[Keys.OPTIONAL_TEXT_MODEL_ID]
                ?.takeIf { it.isNotBlank() }
                ?: GroqModelDefaults.OPTIONAL_TEXT_MODEL,
            aiUploadConsentRequired = prefs[Keys.AI_UPLOAD_CONSENT] ?: true
        )
    }

    suspend fun setPerformanceProfile(profile: PerformanceProfile) {
        context.bbaicDataStore.edit { it[Keys.PERFORMANCE_PROFILE] = profile.name }
    }

    suspend fun setGridMode(gridMode: GridMode) {
        context.bbaicDataStore.edit { it[Keys.GRID_MODE] = gridMode.name }
    }

    suspend fun setShowHorizonLevel(show: Boolean) {
        context.bbaicDataStore.edit { it[Keys.SHOW_HORIZON] = show }
    }

    suspend fun setUiOrientationLocked(locked: Boolean) {
        context.bbaicDataStore.edit { it[Keys.UI_ORIENTATION_LOCKED] = locked }
    }

    suspend fun setVolumeShutterEnabled(enabled: Boolean) {
        context.bbaicDataStore.edit { it[Keys.VOLUME_SHUTTER] = enabled }
    }

    suspend fun saveGroqProxyConfig(
        proxyBaseUrl: String,
        primaryModelId: String,
        optionalTextModelId: String,
        consentRequired: Boolean
    ) {
        context.bbaicDataStore.edit {
            it[Keys.PROXY_BASE_URL] = proxyBaseUrl.trim()
            it[Keys.PRIMARY_MODEL_ID] = primaryModelId.trim()
                .ifEmpty { GroqModelDefaults.INITIAL_VISION_AND_TEXT_MODEL }
            it[Keys.OPTIONAL_TEXT_MODEL_ID] = optionalTextModelId.trim()
                .ifEmpty { GroqModelDefaults.OPTIONAL_TEXT_MODEL }
            it[Keys.AI_UPLOAD_CONSENT] = consentRequired
        }
    }
}
