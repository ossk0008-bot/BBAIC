package com.example.data.repository

import com.example.data.local.SettingsDataStore
import com.example.domain.model.AppSettings
import com.example.domain.model.GridMode
import com.example.domain.model.PerformanceProfile
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun updatePerformanceProfile(profile: PerformanceProfile)
    suspend fun updateGridMode(gridMode: GridMode)
    suspend fun updateShowHorizonLevel(show: Boolean)
    suspend fun updateUiOrientationLocked(locked: Boolean)
    suspend fun updateVolumeShutterEnabled(enabled: Boolean)
    suspend fun updateGroqProxyConfig(
        proxyBaseUrl: String,
        primaryModelId: String,
        optionalTextModelId: String,
        consentRequired: Boolean
    )
}

class DefaultSettingsRepository(
    private val dataStore: SettingsDataStore
) : SettingsRepository {
    override val settings: Flow<AppSettings> = dataStore.settingsFlow

    override suspend fun updatePerformanceProfile(profile: PerformanceProfile) {
        dataStore.setPerformanceProfile(profile)
    }

    override suspend fun updateGridMode(gridMode: GridMode) {
        dataStore.setGridMode(gridMode)
    }

    override suspend fun updateShowHorizonLevel(show: Boolean) {
        dataStore.setShowHorizonLevel(show)
    }

    override suspend fun updateUiOrientationLocked(locked: Boolean) {
        dataStore.setUiOrientationLocked(locked)
    }

    override suspend fun updateVolumeShutterEnabled(enabled: Boolean) {
        dataStore.setVolumeShutterEnabled(enabled)
    }

    override suspend fun updateGroqProxyConfig(
        proxyBaseUrl: String,
        primaryModelId: String,
        optionalTextModelId: String,
        consentRequired: Boolean
    ) {
        dataStore.saveGroqProxyConfig(proxyBaseUrl, primaryModelId, optionalTextModelId, consentRequired)
    }
}
