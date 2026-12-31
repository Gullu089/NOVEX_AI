package com.example

import android.app.Application
import com.example.data.MemoryRepository
import com.example.data.NovexDatabase
import com.example.data.SecurePreferences
import com.example.network.ElevenLabsClient
import com.example.network.OpenRouterClient
import com.example.service.NovexVoiceService
import com.example.util.AppLauncher
import com.example.util.LocationWeatherClient
import com.example.util.SystemTelemetry

class AppContainer(application: Application) {
    val prefs = SecurePreferences(application)
    private val database = NovexDatabase.getInstance(application)
    val memoryRepository = MemoryRepository(database.novexDao())
    val openRouterClient = OpenRouterClient()
    val elevenLabsClient = ElevenLabsClient(application)
    val appLauncher = AppLauncher(application)
    val systemTelemetry = SystemTelemetry(application)
    val locationWeatherClient = LocationWeatherClient(application)

    val controller = NovexController(
        appContext = application,
        prefs = prefs,
        memoryRepository = memoryRepository,
        openRouterClient = openRouterClient,
        elevenLabsClient = elevenLabsClient,
        appLauncher = appLauncher,
        telemetryCollector = systemTelemetry,
        weatherClient = locationWeatherClient
    )
}

class NovexApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        NovexVoiceService.ensureNotificationChannel(this)
        container = AppContainer(this)
    }
}
