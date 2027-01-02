package com.example

import android.content.Context
import com.example.audio.NovexVoiceEngine
import com.example.data.ConversationMessageEntity
import com.example.data.MemoryEntity
import com.example.data.MemoryRepository
import com.example.data.SecurePreferences
import com.example.network.OpenRouterClient
import com.example.service.NovexVoiceService
import com.example.util.AppLauncher
import com.example.util.CodeBlackTapGuard
import com.example.util.LanguageAndCommandParser
import com.example.util.LocationWeatherClient
import com.example.util.NovexCommand
import com.example.util.NovexLanguage
import com.example.util.SystemTelemetry
import com.example.util.SystemTelemetrySnapshot
import com.example.util.WeatherLocationSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class NovexVoiceState {
    OFFLINE,
    INITIALIZING,
    LISTENING,
    PROCESSING,
    SPEAKING,
    CODE_BLACK
}

data class NovexRuntimeState(
    val poweredOn: Boolean = false,
    val serviceRunning: Boolean = false,
    val voiceState: NovexVoiceState = NovexVoiceState.OFFLINE,
    val detectedLanguage: String = "en",
    val partialTranscript: String = "",
    val statusDetail: String = "System Standby",
    val audioLevel: Float = 0f,
    val codeBlackActive: Boolean = false,
    val codeBlackTapCount: Int = 0,
    val telemetry: SystemTelemetrySnapshot? = null,
    val weather: WeatherLocationSnapshot = WeatherLocationSnapshot(available = false),
    val memories: List<MemoryEntity> = emptyList(),
    val messages: List<ConversationMessageEntity> = emptyList(),
    val selectedVoiceSummary: String = "Detecting local voices…",
    val atlasVoiceSummary: String = "Detecting device voices…",
    val novaVoiceSummary: String = "Detecting device voices…",
    val activeVoiceProfile: String = "atlas"
)

/**
 * Central state & orchestration hub shared by MainActivity, WebView JS Bridge,
 * and NovexVoiceService so background operation, voice state, Code Black, and
 * UI telemetry stay strictly synchronized.
 */
class NovexController(
    private val appContext: Context,
    val prefs: SecurePreferences,
    val memoryRepository: MemoryRepository,
    val openRouterClient: OpenRouterClient,
    val appLauncher: AppLauncher,
    val telemetryCollector: SystemTelemetry,
    val weatherClient: LocationWeatherClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val codeBlackTapGuard = CodeBlackTapGuard(requiredTaps = 4, windowMs = 3_000L)

    private val _stateFlow = MutableStateFlow(
        NovexRuntimeState(
            codeBlackActive = prefs.codeBlackActive,
            voiceState = if (prefs.codeBlackActive) NovexVoiceState.CODE_BLACK else NovexVoiceState.OFFLINE,
            statusDetail = if (prefs.codeBlackActive) "CODE BLACK ACTIVE" else "System Standby — Disconnected",
            activeVoiceProfile = prefs.voiceProfile
        )
    )
    val stateFlow: StateFlow<NovexRuntimeState> = _stateFlow.asStateFlow()

    val voiceEngine = NovexVoiceEngine(
        context = appContext,
        prefs = prefs,
        onTranscriptFinal = { spoken -> handleUserInput(spoken, fromVoice = true) },
        onTranscriptPartial = { partial ->
            _stateFlow.update { it.copy(partialTranscript = partial) }
        },
        onRmsLevel = { level ->
            _stateFlow.update { it.copy(audioLevel = level) }
        },
        onSpeakingStateChanged = { speaking ->
            _stateFlow.update { cur ->
                if (cur.codeBlackActive) {
                    cur
                } else if (speaking) {
                    cur.copy(voiceState = NovexVoiceState.SPEAKING, statusDetail = "Speaking response…")
                } else if (cur.poweredOn && cur.voiceState == NovexVoiceState.SPEAKING) {
                    cur.copy(voiceState = NovexVoiceState.LISTENING, statusDetail = "Listening…")
                } else cur
            }
            if (_stateFlow.value.serviceRunning && !_stateFlow.value.codeBlackActive) {
                NovexVoiceService.updateStatus(
                    appContext,
                    if (speaking) appContext.getString(R.string.novex_notif_speaking)
                    else appContext.getString(R.string.novex_notif_listening)
                )
            }
        },
        onListeningStateChanged = { listening ->
            _stateFlow.update { cur ->
                if (cur.codeBlackActive || cur.voiceState == NovexVoiceState.SPEAKING || cur.voiceState == NovexVoiceState.PROCESSING) {
                    cur
                } else if (listening && cur.poweredOn) {
                    cur.copy(voiceState = NovexVoiceState.LISTENING, statusDetail = "Listening…")
                } else cur
            }
        },
        onVoiceError = { message ->
            _stateFlow.update { it.copy(statusDetail = message) }
        },
        onVoiceProfileUpdated = { summary ->
            _stateFlow.update { it.copy(selectedVoiceSummary = summary) }
        },
        onVoiceProfilesUpdated = { atlasSum, novaSum ->
            _stateFlow.update { it.copy(atlasVoiceSummary = atlasSum, novaVoiceSummary = novaSum) }
        }
    )

    private var telemetryJob: Job? = null
    private var weatherJob: Job? = null
    private var startedGreetingPlayed = false

    init {
        // Observe Room database reactively
        scope.launch {
            memoryRepository.allMemories.collect { list ->
                _stateFlow.update { it.copy(memories = list) }
            }
        }
        scope.launch {
            memoryRepository.conversation.collect { msgs ->
                _stateFlow.update { it.copy(messages = msgs) }
            }
        }
        startTelemetryLoop()
        startWeatherLoop()
        if (prefs.codeBlackActive) {
            voiceEngine.startAlarmLoop()
        }
    }

    private fun startTelemetryLoop() {
        telemetryJob?.cancel()
        telemetryJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val snap = telemetryCollector.snapshot()
                _stateFlow.update { it.copy(telemetry = snap) }
                delay(2000L)
            }
        }
    }

    private fun startWeatherLoop() {
        weatherJob?.cancel()
        weatherJob = scope.launch {
            while (isActive) {
                if (weatherClient.hasLocationPermission()) {
                    refreshWeatherNow()
                }
                delay(prefs.weatherAutoRefreshMinutes * 60_000L)
            }
        }
    }

    fun refreshWeatherNow() {
        scope.launch {
            val snap = weatherClient.fetchLiveWeather()
            _stateFlow.update { it.copy(weather = snap) }
        }
    }

    fun powerOn() {
        if (_stateFlow.value.poweredOn) return
        startedGreetingPlayed = false
        _stateFlow.update {
            it.copy(
                poweredOn = true,
                voiceState = if (it.codeBlackActive) NovexVoiceState.CODE_BLACK else NovexVoiceState.INITIALIZING,
                statusDetail = if (it.codeBlackActive) "CODE BLACK ACTIVE" else "Initializing NOVEX core…"
            )
        }
        NovexVoiceService.start(appContext)
    }

    fun onServiceStarted() {
        _stateFlow.update { it.copy(serviceRunning = true, poweredOn = true) }
        if (_stateFlow.value.codeBlackActive) {
            voiceEngine.startAlarmLoop()
            return
        }
        if (!startedGreetingPlayed) {
            startedGreetingPlayed = true
            val greeting = if (prefs.languageMode == "ne") {
                "नमस्ते! म नोभेक्स हुँ, तपाईंको व्यक्तिगत एआई सहायक। म अब अनलाइन छु। म तपाईंलाई कसरी मद्दत गर्न सक्छु?"
            } else {
                "Hello! I am NOVEX, your personal AI assistant. I am now online. How can I help you?"
            }
            val lang = if (prefs.languageMode == "ne") NovexLanguage.NEPALI else NovexLanguage.ENGLISH
            scope.launch {
                memoryRepository.addMessage("assistant", greeting, lang.code)
            }
            voiceEngine.speak(greeting, lang, resumeAfter = prefs.autoStartListeningOnPowerOn) {
                if (prefs.autoStartListeningOnPowerOn && _stateFlow.value.poweredOn && !_stateFlow.value.codeBlackActive) {
                    voiceEngine.startContinuousListening()
                }
            }
        } else if (prefs.autoStartListeningOnPowerOn) {
            voiceEngine.startContinuousListening()
        }
    }

    fun powerOff() {
        startedGreetingPlayed = false
        voiceEngine.stopAll()
        NovexVoiceService.stop(appContext)
        _stateFlow.update { cur ->
            cur.copy(
                poweredOn = false,
                serviceRunning = false,
                partialTranscript = "",
                audioLevel = 0f,
                voiceState = if (cur.codeBlackActive) NovexVoiceState.CODE_BLACK else NovexVoiceState.OFFLINE,
                statusDetail = if (cur.codeBlackActive) "CODE BLACK ACTIVE" else "System Standby"
            )
        }
    }

    fun powerOffFromService() {
        startedGreetingPlayed = false
        voiceEngine.stopAll()
        _stateFlow.update { cur ->
            cur.copy(
                poweredOn = false,
                serviceRunning = false,
                partialTranscript = "",
                audioLevel = 0f,
                voiceState = if (cur.codeBlackActive) NovexVoiceState.CODE_BLACK else NovexVoiceState.OFFLINE,
                statusDetail = if (cur.codeBlackActive) "CODE BLACK ACTIVE" else "System Standby"
            )
        }
    }

    fun handleUserInput(rawInput: String, fromVoice: Boolean = false) {
        val text = rawInput.trim()
        if (text.isEmpty()) return

        _stateFlow.update { it.copy(partialTranscript = "") }

        val lang = LanguageAndCommandParser.detectLanguage(text, prefs.languageMode)
        val command = LanguageAndCommandParser.parseCommand(text)

        // While Code Black is active, ordinary voice/chat commands do NOT deactivate it!
        if (_stateFlow.value.codeBlackActive) {
            if (command !is NovexCommand.ActivateCodeBlack) {
                if (_stateFlow.value.poweredOn && fromVoice) {
                    voiceEngine.resumeListeningIfEnabled()
                }
                return
            }
        }

        _stateFlow.update { it.copy(detectedLanguage = lang.code) }

        scope.launch {
            memoryRepository.addMessage("user", text, lang.code)
        }

        when (command) {
            is NovexCommand.ActivateCodeBlack -> activateCodeBlack()
            is NovexCommand.PowerOff -> {
                val msg = if (lang == NovexLanguage.NEPALI) {
                    "नोभेक्स बन्द हुँदैछ। अलविदा।"
                } else {
                    "Powering down NOVEX. Going offline."
                }
                scope.launch { memoryRepository.addMessage("assistant", msg, lang.code) }
                voiceEngine.speak(msg, lang, resumeAfter = false) {
                    powerOff()
                }
            }
            is NovexCommand.OpenApp -> {
                val res = appLauncher.openApp(command.appKey)
                respondAndSpeak(if (lang == NovexLanguage.NEPALI) res.messageNe else res.messageEn, lang)
            }
            is NovexCommand.OpenWebsite -> {
                val res = appLauncher.openWebsite(command.url)
                respondAndSpeak(if (lang == NovexLanguage.NEPALI) res.messageNe else res.messageEn, lang)
            }
            is NovexCommand.SearchGoogle -> {
                val res = appLauncher.searchGoogle(command.query)
                respondAndSpeak(if (lang == NovexLanguage.NEPALI) res.messageNe else res.messageEn, lang)
            }
            is NovexCommand.OpenMapsNavigation -> {
                val res = appLauncher.openMaps(command.destination)
                respondAndSpeak(if (lang == NovexLanguage.NEPALI) res.messageNe else res.messageEn, lang)
            }
            is NovexCommand.ShareText -> {
                val res = appLauncher.shareText(command.text)
                respondAndSpeak(if (lang == NovexLanguage.NEPALI) res.messageNe else res.messageEn, lang)
            }
            is NovexCommand.CopyText -> {
                val res = appLauncher.copyText(command.text)
                respondAndSpeak(if (lang == NovexLanguage.NEPALI) res.messageNe else res.messageEn, lang)
            }
            is NovexCommand.SaveMemory -> {
                scope.launch {
                    if (command.category == "identity" && command.content.startsWith("User's name is ")) {
                        prefs.userName = command.content.removePrefix("User's name is ").trim()
                    }
                    memoryRepository.addMemory(command.category, command.content)
                    val reply = if (lang == NovexLanguage.NEPALI) {
                        "मैले यो सम्झनामा सुरक्षित गरेँ।"
                    } else {
                        "Saved to persistent memory: ${command.content}"
                    }
                    respondAndSpeak(reply, lang)
                }
            }
            is NovexCommand.Chat -> askOpenRouter(text, lang)
        }
    }

    private fun askOpenRouter(prompt: String, lang: NovexLanguage) {
        voiceEngine.pauseListeningForProcessing()
        _stateFlow.update {
            it.copy(voiceState = NovexVoiceState.PROCESSING, statusDetail = "Processing neural request…")
        }
        if (_stateFlow.value.serviceRunning) {
            NovexVoiceService.updateStatus(appContext, appContext.getString(R.string.novex_notif_processing))
        }

        scope.launch {
            val memories = if (prefs.memoryEnabled) memoryRepository.getRecentMemories(20) else emptyList()
            val history = memoryRepository.getRecentMessages(14)

            val result = openRouterClient.chat(
                endpoint = prefs.openRouterEndpoint,
                apiKey = prefs.openRouterApiKey,
                model = prefs.openRouterModel,
                userPrompt = prompt,
                replyLanguage = lang,
                userName = prefs.userName,
                memories = memories,
                recentHistory = history
            )

            respondAndSpeak(result.reply, lang)
        }
    }

    private fun respondAndSpeak(message: String, lang: NovexLanguage) {
        scope.launch {
            memoryRepository.addMessage("assistant", message, lang.code)
        }
        if (_stateFlow.value.codeBlackActive) return

        val shouldResumeListening = _stateFlow.value.poweredOn && prefs.autoStartListeningOnPowerOn
        voiceEngine.speak(message, lang, resumeAfter = shouldResumeListening) {
            if (shouldResumeListening) {
                voiceEngine.resumeListeningIfEnabled()
            } else {
                _stateFlow.update {
                    it.copy(
                        voiceState = if (it.poweredOn) NovexVoiceState.LISTENING else NovexVoiceState.OFFLINE,
                        statusDetail = if (it.poweredOn) "Online" else "System Standby"
                    )
                }
            }
        }
    }

    fun activateCodeBlack() {
        codeBlackTapGuard.reset()
        prefs.codeBlackActive = true
        _stateFlow.update {
            it.copy(
                codeBlackActive = true,
                codeBlackTapCount = 0,
                voiceState = NovexVoiceState.CODE_BLACK,
                statusDetail = "CODE BLACK — EMERGENCY MODE ACTIVATED"
            )
        }
        if (_stateFlow.value.serviceRunning) {
            NovexVoiceService.updateStatus(appContext, appContext.getString(R.string.novex_notif_code_black))
        }
        scope.launch {
            memoryRepository.addMessage(
                "system",
                "CODE BLACK activated. Tap the top-right corner 4 times within 3 seconds to deactivate.",
                "en"
            )
        }
        voiceEngine.pauseListeningForProcessing()
        voiceEngine.startAlarmLoop()
        voiceEngine.speak(
            "Warning! Code Black has been activated.",
            NovexLanguage.ENGLISH,
            resumeAfter = false
        )
    }

    fun registerCodeBlackCornerTap(): CodeBlackTapGuard.TapResult {
        val result = codeBlackTapGuard.registerCornerTap()
        _stateFlow.update { it.copy(codeBlackTapCount = if (result.deactivated) 0 else result.tapCount) }
        if (result.deactivated) {
            deactivateCodeBlack()
        } else {
            // Reset visual tap indicator smoothly if the 3s window lapses
            val snapshotCount = result.tapCount
            scope.launch {
                delay(3_050L)
                if (_stateFlow.value.codeBlackActive && _stateFlow.value.codeBlackTapCount == snapshotCount) {
                    codeBlackTapGuard.reset()
                    _stateFlow.update { it.copy(codeBlackTapCount = 0) }
                }
            }
        }
        return result
    }

    private fun deactivateCodeBlack() {
        prefs.codeBlackActive = false
        voiceEngine.stopAlarmLoop()
        _stateFlow.update { cur ->
            cur.copy(
                codeBlackActive = false,
                codeBlackTapCount = 0,
                voiceState = if (cur.poweredOn) NovexVoiceState.LISTENING else NovexVoiceState.OFFLINE,
                statusDetail = if (cur.poweredOn) "Systems normal — Listening…" else "System Standby"
            )
        }
        if (_stateFlow.value.serviceRunning) {
            NovexVoiceService.updateStatus(appContext, appContext.getString(R.string.novex_notif_listening))
        }
        scope.launch {
            memoryRepository.addMessage("assistant", "Code Black deactivated. Systems normal.", "en")
        }
        val shouldResume = _stateFlow.value.poweredOn && prefs.autoStartListeningOnPowerOn
        voiceEngine.speak("Code Black deactivated. Systems normal.", NovexLanguage.ENGLISH, resumeAfter = shouldResume) {
            if (shouldResume) {
                voiceEngine.startContinuousListening()
            }
        }
    }

    fun stopSpeech() {
        voiceEngine.stopSpeechOnly()
        _stateFlow.update { cur ->
            if (cur.codeBlackActive) {
                cur
            } else if (cur.poweredOn) {
                cur.copy(voiceState = NovexVoiceState.LISTENING, statusDetail = "Speech stopped — Listening…")
            } else {
                cur.copy(voiceState = NovexVoiceState.OFFLINE, statusDetail = "Speech stopped")
            }
        }
        val cur = _stateFlow.value
        if (cur.poweredOn && prefs.autoStartListeningOnPowerOn && !cur.codeBlackActive) {
            voiceEngine.resumeListeningIfEnabled()
        }
    }

    fun setVoiceProfile(profileKey: String) {
        val clean = if (profileKey == "nova") "nova" else "atlas"
        prefs.voiceProfile = clean
        _stateFlow.update {
            it.copy(
                activeVoiceProfile = clean,
                selectedVoiceSummary = if (clean == "nova") it.novaVoiceSummary else it.atlasVoiceSummary
            )
        }
    }

    fun previewVoice(profileKey: String, languageCode: String) {
        val lang = if (languageCode == "ne") NovexLanguage.NEPALI else NovexLanguage.ENGLISH
        voiceEngine.previewVoice(
            profileKey = if (profileKey == "nova") "nova" else "atlas",
            language = lang,
            resumeAfter = _stateFlow.value.poweredOn && prefs.autoStartListeningOnPowerOn
        )
    }

    fun testVoice(languageCode: String) {
        previewVoice(prefs.voiceProfile, languageCode)
    }

    fun openCurrentLocationOnMaps() {
        val w = _stateFlow.value.weather
        if (w.available && (w.latitude != 0.0 || w.longitude != 0.0)) {
            appLauncher.openCoordinatesOnMap(w.latitude, w.longitude, w.locationLabel)
        } else {
            appLauncher.openApp("maps")
        }
    }

    fun deleteMemory(id: Long) {
        scope.launch { memoryRepository.deleteMemory(id) }
    }

    fun clearAllMemories() {
        scope.launch { memoryRepository.clearAllMemories() }
    }

    fun addManualMemory(category: String, content: String) {
        scope.launch { memoryRepository.addMemory(category, content) }
    }

    fun clearConversation() {
        scope.launch { memoryRepository.clearConversation() }
    }
}
