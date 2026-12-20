package com.example.core.di

import android.content.Context
import com.example.core.ai.GroqAIService
import com.example.core.camera.CameraCapabilitiesManager
import com.example.core.camera.CameraEngine
import com.example.core.security.AuthTokenProvider
import com.example.core.security.UnauthenticatedTokenProvider
import com.example.core.sensors.HorizonSensorManager
import com.example.data.local.BbaicDatabase
import com.example.data.local.SettingsDataStore
import com.example.data.repository.DefaultMediaRepository
import com.example.data.repository.DefaultSettingsRepository
import com.example.data.repository.MediaRepository
import com.example.data.repository.SettingsRepository

/**
 * Manual constructor-injection container for Phases 1–4.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: BbaicDatabase by lazy { BbaicDatabase.getInstance(appContext) }
    val mediaRepository: MediaRepository by lazy { DefaultMediaRepository(appContext, database.mediaItemDao()) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(appContext) }
    val settingsRepository: SettingsRepository by lazy { DefaultSettingsRepository(settingsDataStore) }
    val capabilitiesManager: CameraCapabilitiesManager by lazy { CameraCapabilitiesManager(appContext) }
    val cameraEngine: CameraEngine by lazy { CameraEngine(appContext) }
    val horizonSensorManager: HorizonSensorManager by lazy { HorizonSensorManager(appContext) }
    val authTokenProvider: AuthTokenProvider by lazy { UnauthenticatedTokenProvider() }
    val groqAIService: GroqAIService by lazy { GroqAIService(authTokenProvider) }
    val liveEnhanceController: com.example.core.ai.LiveEnhanceController by lazy {
        com.example.core.ai.LiveEnhanceController(groqAIService)
    }
}
