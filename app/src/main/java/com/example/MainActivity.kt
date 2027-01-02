package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.NovexHudScreen
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.delay

/**
 * MainActivity hosting NOVEX's pure native Jetpack Compose holographic HUD.
 * Rendering natively eliminates Android WebView / Chromium initialization warnings
 * ("Seed missing signature") and renderer crashes while keeping smooth 60fps visuals
 * connected directly to NovexController and NovexVoiceService.
 */
class MainActivity : ComponentActivity() {

    private lateinit var controller: NovexController
    private var pendingPowerOnAfterPerm = false
    private var pendingWeatherAfterPerm = false
    private var toastState by mutableStateOf<String?>(null)
    private var micPermissionGranted by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission()
        micPermissionGranted = micGranted
        val locGranted = results[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            controller.weatherClient.hasLocationPermission()

        if (pendingPowerOnAfterPerm) {
            pendingPowerOnAfterPerm = false
            if (!micGranted) {
                showToast("Microphone permission is needed for continuous voice.")
            }
            controller.powerOn()
        }

        if (locGranted && (pendingWeatherAfterPerm || !controller.stateFlow.value.weather.available)) {
            pendingWeatherAfterPerm = false
            controller.refreshWeatherNow()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }

        controller = (application as NovexApplication).container.controller
        micPermissionGranted = hasMicPermission()

        if (controller.weatherClient.hasLocationPermission()) {
            controller.refreshWeatherNow()
        }

        setContent {
            MyApplicationTheme {
                val state by controller.stateFlow.collectAsStateWithLifecycle()

                LaunchedEffect(toastState) {
                    if (toastState != null) {
                        delay(2200L)
                        toastState = null
                    }
                }

                NovexHudScreen(
                    state = state,
                    prefs = controller.prefs,
                    micPermissionGranted = micPermissionGranted,
                    toastMessage = toastState,
                    onTogglePower = {
                        if (controller.stateFlow.value.poweredOn) {
                            controller.powerOff()
                        } else {
                            requestRuntimePermissionsForPowerOn()
                        }
                    },
                    onSendMessage = { text -> controller.handleUserInput(text, fromVoice = false) },
                    onRefreshWeather = { requestLocationAndRefresh() },
                    onOpenMaps = { controller.openCurrentLocationOnMaps() },
                    onSaveBrain = { apiKey, model, endpoint, lang ->
                        val prefs = controller.prefs
                        if (apiKey.isNotBlank()) prefs.openRouterApiKey = apiKey.trim()
                        if (model.isNotBlank()) prefs.openRouterModel = model.trim()
                        if (endpoint.isNotBlank()) {
                            if (controller.openRouterClient.isEndpointValid(endpoint)) {
                                prefs.openRouterEndpoint = endpoint.trim()
                            } else {
                                showToast("Endpoint must use https://")
                            }
                        }
                        prefs.languageMode = lang
                    },
                    onSaveVoice = { profile, pitchOffset, deepness, bass, speed, volume, cinematicFx, sensitivity ->
                        val prefs = controller.prefs
                        prefs.voiceProfile = profile
                        prefs.voicePitchOffset = pitchOffset
                        prefs.voiceDeepness = deepness
                        prefs.voiceBass = bass
                        prefs.speechSpeed = speed
                        prefs.voiceVolume = volume
                        prefs.cinematicFxEnabled = cinematicFx
                        prefs.voiceSensitivity = sensitivity
                        controller.setVoiceProfile(profile)
                    },
                    onSelectVoiceProfile = { profile -> controller.setVoiceProfile(profile) },
                    onPreviewVoice = { profile, lang -> controller.previewVoice(profile, lang) },
                    onStopVoice = { controller.stopSpeech() },
                    onTestVoice = { lang -> controller.testVoice(lang) },
                    onAddMemory = { cat, content -> controller.addManualMemory(cat, content) },
                    onDeleteMemory = { id -> controller.deleteMemory(id) },
                    onClearMemories = { controller.clearAllMemories() },
                    onClearConversation = { controller.clearConversation() },
                    onSaveSystemFlags = { name, memEn, unit, refresh, autoL, wakeL, theme, cbS ->
                        val prefs = controller.prefs
                        prefs.userName = name
                        prefs.memoryEnabled = memEn
                        prefs.weatherUnit = unit
                        prefs.weatherAutoRefreshMinutes = refresh
                        prefs.autoStartListeningOnPowerOn = autoL
                        prefs.wakeLockEnabled = wakeL
                        prefs.hudTheme = theme
                        prefs.codeBlackSoundEnabled = cbS
                    },
                    onRequestPermissions = { requestAllPermissions() },
                    onOpenBatteryOpt = { openBatteryOptimizationSettings() },
                    onOpenNotifSettings = { openNotificationSettings() },
                    onActivateCodeBlack = { controller.activateCodeBlack() },
                    onCodeBlackCornerTap = { controller.registerCodeBlackCornerTap() },
                    onToast = { showToast(it) }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        micPermissionGranted = hasMicPermission()
        if (controller.weatherClient.hasLocationPermission() && !controller.stateFlow.value.weather.available) {
            controller.refreshWeatherNow()
        }
    }

    private fun showToast(message: String) {
        toastState = message
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestRuntimePermissionsForPowerOn() {
        val needed = mutableListOf<String>()
        if (!hasMicPermission()) needed.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (!controller.weatherClient.hasLocationPermission()) {
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION)
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (needed.isEmpty()) {
            controller.powerOn()
        } else {
            pendingPowerOnAfterPerm = true
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    private fun requestLocationAndRefresh() {
        if (controller.weatherClient.hasLocationPermission()) {
            controller.refreshWeatherNow()
            showToast("Updating GPS & weather…")
        } else {
            pendingWeatherAfterPerm = true
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION
                )
            )
        }
    }

    private fun requestAllPermissions() {
        val needed = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        pendingWeatherAfterPerm = true
        permissionLauncher.launch(needed.toTypedArray())
    }

    private fun openBatteryOptimizationSettings() {
        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        val intent = if (pm != null && !pm.isIgnoringBatteryOptimizations(packageName)) {
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
        } else {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun openNotificationSettings() {
        val intent = Intent().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                action = Settings.ACTION_APP_NOTIFICATION_SETTINGS
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            } else {
                action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                data = Uri.parse("package:$packageName")
            }
        }
        runCatching { startActivity(intent) }
    }
}
