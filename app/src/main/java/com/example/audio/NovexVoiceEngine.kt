package com.example.audio

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import com.example.data.SecurePreferences
import com.example.util.NovexLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Local DOOM-inspired NOVEX voice engine.
 * - Zero ElevenLabs or paid voice APIs.
 * - Dynamically inspects available Android TTS voices without hardcoding unavailable names
 *   or guaranteeing voice gender.
 * - Synthesizes speech to cache WAV and applies real-time-style PCM DSP processing
 *   (low-frequency EQ boost, clarity presence, subtle tanh saturation, dynamic compression,
 *   and subtle dark cinematic reverb) via DoomAudioProcessor.
 * - Gracefully falls back to direct TextToSpeech.speak() if file synthesis or DSP fails.
 * - Supports English and Nepali text, immediate stop, and continuous SpeechRecognizer control.
 */
class NovexVoiceEngine(
    private val context: Context,
    private val prefs: SecurePreferences,
    private val onTranscriptFinal: (String) -> Unit,
    private val onTranscriptPartial: (String) -> Unit,
    private val onRmsLevel: (Float) -> Unit,
    private val onSpeakingStateChanged: (Boolean) -> Unit,
    private val onListeningStateChanged: (Boolean) -> Unit,
    private val onVoiceError: (String) -> Unit,
    private val onVoiceProfileUpdated: (String) -> Unit = {},
    private val onVoiceProfilesUpdated: (atlasSummary: String, novaSummary: String) -> Unit = { _, _ -> }
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var mediaPlayer: MediaPlayer? = null
    private var ttsReady: Boolean = false
    private var pendingSpeak: (() -> Unit)? = null
    private var pendingSynthComplete: (() -> Unit)? = null
    private var pendingSynthError: (() -> Unit)? = null
    private var currentUtteranceFile: File? = null

    private var atlasEnglishVoice: Voice? = null
    private var atlasNepaliVoice: Voice? = null
    private var novaEnglishVoice: Voice? = null
    private var novaNepaliVoice: Voice? = null
    var selectedVoiceSummary: String = "Detecting local voices…"
        private set
    var atlasVoiceSummary: String = "Detecting device voices…"
        private set
    var novaVoiceSummary: String = "Detecting device voices…"
        private set

    @Volatile
    private var continuousEnabled: Boolean = false

    @Volatile
    private var isSpeaking: Boolean = false

    @Volatile
    private var isListening: Boolean = false

    @Volatile
    private var isPausedForProcessing: Boolean = false

    private var consecutiveErrors: Int = 0
    private var alarmJob: Job? = null
    private var dspJob: Job? = null
    private var amplitudeJob: Job? = null
    private var restartRunnable: Runnable? = null

    init {
        mainHandler.post {
            runCatching {
                textToSpeech = TextToSpeech(context.applicationContext, this)
            }.onFailure {
                selectedVoiceSummary = "TextToSpeech engine unavailable"
                onVoiceProfileUpdated(selectedVoiceSummary)
            }
        }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            selectBestAvailableVoices()
            textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId?.startsWith("synth_") == true) return
                    mainHandler.post {
                        isSpeaking = true
                        onSpeakingStateChanged(true)
                    }
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId?.startsWith("synth_") == true) {
                        val cb = pendingSynthComplete
                        pendingSynthComplete = null
                        pendingSynthError = null
                        cb?.invoke()
                        return
                    }
                    mainHandler.post { finishSpeaking() }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId?.startsWith("synth_") == true) {
                        val cb = pendingSynthError
                        pendingSynthComplete = null
                        pendingSynthError = null
                        cb?.invoke()
                        return
                    }
                    mainHandler.post { finishSpeaking() }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId?.startsWith("synth_") == true) {
                        val cb = pendingSynthError
                        pendingSynthComplete = null
                        pendingSynthError = null
                        cb?.invoke()
                        return
                    }
                    mainHandler.post { finishSpeaking() }
                }
            })
            pendingSpeak?.let {
                pendingSpeak = null
                it.invoke()
            }
        } else {
            selectedVoiceSummary = "TTS initialization failed"
            onVoiceProfileUpdated(selectedVoiceSummary)
        }
    }

    private fun selectBestAvailableVoices() {
        val voices = runCatching { textToSpeech?.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        if (voices.isEmpty()) {
            atlasEnglishVoice = null
            atlasNepaliVoice = null
            novaEnglishVoice = null
            novaNepaliVoice = null
            atlasVoiceSummary = "Unavailable — device exposes no voice list (using system default)"
            novaVoiceSummary = "Unavailable — device exposes no voice list (using system default)"
            selectedVoiceSummary = atlasVoiceSummary
            onVoiceProfileUpdated(selectedVoiceSummary)
            onVoiceProfilesUpdated(atlasVoiceSummary, novaVoiceSummary)
            return
        }

        val maleHints = Regex("(male|man|baritone|bass|deep|iob|iom|iol|gbd|gbb|sfg|tpf|tpd|rishi|prabhat|david|daniel|george|mark|arthur|adam|alex)", RegexOption.IGNORE_CASE)
        val femaleHints = Regex("(female|woman|girl|samantha|victoria|karen|moira|tessa|fiona|heera|neerja|kalpana|swara|tpc|iog|iof|gbc|gba)", RegexOption.IGNORE_CASE)

        fun scoreVoice(v: Voice, langPrefix: String, preferMale: Boolean): Int {
            val lang = v.locale?.toLanguageTag()?.lowercase(Locale.ROOT).orEmpty()
            var score = when {
                langPrefix == "en" && (lang.startsWith("en-us") || lang.startsWith("en-gb")) -> 30
                langPrefix == "en" && lang.startsWith("en") -> 20
                langPrefix == "ne" && lang.startsWith("ne") -> 50
                langPrefix == "ne" && lang.startsWith("hi") -> 22
                else -> return -1000
            }
            if (!v.isNetworkConnectionRequired) score += 12
            val isMaleHit = maleHints.containsMatchIn(v.name)
            val isFemaleHit = femaleHints.containsMatchIn(v.name)
            if (preferMale) {
                if (isMaleHit) score += 28
                if (isFemaleHit) score -= 24
            } else {
                if (isFemaleHit) score += 28
                if (isMaleHit) score -= 24
            }
            if (v.quality >= Voice.QUALITY_HIGH) score += 6
            return score
        }

        fun pick(langPrefix: String, preferMale: Boolean): Voice? =
            voices.map { it to scoreVoice(it, langPrefix, preferMale) }
                .filter { it.second > -500 }
                .maxByOrNull { it.second }
                ?.first

        atlasEnglishVoice = pick("en", preferMale = true)
        atlasNepaliVoice = pick("ne", preferMale = true)
        novaEnglishVoice = pick("en", preferMale = false)
        novaNepaliVoice = pick("ne", preferMale = false)

        atlasVoiceSummary = when {
            atlasEnglishVoice != null && maleHints.containsMatchIn(atlasEnglishVoice!!.name) ->
                "${atlasEnglishVoice!!.name} (closest male-leaning match — not guaranteed)"
            atlasEnglishVoice != null ->
                "No labeled male voice on device · fallback: ${atlasEnglishVoice!!.name}"
            else -> "No English male voice available on this device"
        }
        novaVoiceSummary = when {
            novaEnglishVoice != null && femaleHints.containsMatchIn(novaEnglishVoice!!.name) ->
                "${novaEnglishVoice!!.name} (closest female-leaning match — not guaranteed)"
            novaEnglishVoice != null ->
                "No labeled female voice on device · fallback: ${novaEnglishVoice!!.name}"
            else -> "No English female voice available on this device"
        }
        selectedVoiceSummary = if (prefs.voiceProfile == "nova") novaVoiceSummary else atlasVoiceSummary
        onVoiceProfileUpdated(selectedVoiceSummary)
        onVoiceProfilesUpdated(atlasVoiceSummary, novaVoiceSummary)
    }

    fun hasMicrophonePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun startContinuousListening() {
        continuousEnabled = true
        isPausedForProcessing = false
        consecutiveErrors = 0
        mainHandler.post {
            if (!isSpeaking) {
                startRecognitionInternal()
            }
        }
    }

    fun pauseListeningForProcessing() {
        isPausedForProcessing = true
        mainHandler.post { stopRecognitionInternal() }
    }

    fun resumeListeningIfEnabled() {
        isPausedForProcessing = false
        if (continuousEnabled && !isSpeaking) {
            scheduleRestart(220L)
        }
    }

    fun stopSpeechOnly() {
        dspJob?.cancel()
        dspJob = null
        amplitudeJob?.cancel()
        amplitudeJob = null
        pendingSynthComplete = null
        pendingSynthError = null
        pendingFinishCallback = null
        stopMediaPlayer()
        mainHandler.post {
            runCatching { textToSpeech?.stop() }
            isSpeaking = false
            onSpeakingStateChanged(false)
            onRmsLevel(0f)
        }
        currentUtteranceFile?.delete()
        currentUtteranceFile = null
    }

    fun stopAll() {
        continuousEnabled = false
        isPausedForProcessing = false
        stopAlarmLoop()
        stopSpeechOnly()
        mainHandler.post {
            cancelScheduledRestart()
            stopRecognitionInternal()
        }
    }

    fun speak(
        text: String,
        language: NovexLanguage,
        resumeAfter: Boolean = true,
        profileOverride: String? = null,
        onDone: (() -> Unit)? = null
    ) {
        val cleaned = text
            .replace(Regex("```[\\s\\S]*?```"), "Code snippet ready on screen.")
            .replace(Regex("[*_#`]+"), "")
            .trim()
            .take(1400)

        if (cleaned.isEmpty()) {
            onDone?.invoke()
            if (resumeAfter && continuousEnabled) resumeListeningIfEnabled()
            return
        }

        val activeProfile = profileOverride ?: prefs.voiceProfile
        stopSpeechOnly()

        mainHandler.post {
            stopRecognitionInternal()
            isSpeaking = true
            onSpeakingStateChanged(true)
        }

        val finishCallback = {
            amplitudeJob?.cancel()
            amplitudeJob = null
            mainHandler.post {
                isSpeaking = false
                onSpeakingStateChanged(false)
                onRmsLevel(0f)
                onDone?.invoke()
                if (resumeAfter && continuousEnabled && !isPausedForProcessing) {
                    scheduleRestart(300L)
                }
            }
            Unit
        }

        if (prefs.cinematicFxEnabled) {
            speakWithDoomDsp(cleaned, language, activeProfile, finishCallback)
        } else {
            speakDirectTts(cleaned, language, activeProfile, finishCallback)
        }
    }

    fun previewVoice(
        profileKey: String,
        language: NovexLanguage,
        resumeAfter: Boolean = false,
        onDone: (() -> Unit)? = null
    ) {
        val sample = if (language == NovexLanguage.NEPALI) {
            if (profileKey == "nova") "नमस्ते। म नोभा हुँ, तपाईंको प्राकृतिक एआई आवाज।"
            else "नमस्ते। म एटलस हुँ। नोभेक्स आवाज प्रणाली सक्रिय छ।"
        } else {
            if (profileKey == "nova") "Hello. I am NOVA, your calm and clear conversational AI voice."
            else "Systems online. I am ATLAS, standing by for your command."
        }
        speak(sample, language, resumeAfter = resumeAfter, profileOverride = profileKey, onDone = onDone)
    }

    private fun configureTtsForLanguage(tts: TextToSpeech, language: NovexLanguage, profileKey: String) {
        val isNova = profileKey == "nova"
        if (language == NovexLanguage.NEPALI) {
            val neVoice = if (isNova) novaNepaliVoice else atlasNepaliVoice
            if (neVoice != null) {
                runCatching { tts.voice = neVoice }
            } else {
                val res = tts.setLanguage(Locale("ne", "NP"))
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    val hiRes = tts.setLanguage(Locale("hi", "IN"))
                    if (hiRes == TextToSpeech.LANG_MISSING_DATA || hiRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts.setLanguage(Locale.US)
                    }
                }
            }
        } else {
            val enVoice = if (isNova) novaEnglishVoice else atlasEnglishVoice
            if (enVoice != null) {
                runCatching { tts.voice = enVoice }
            } else {
                tts.setLanguage(Locale.US)
            }
        }

        // ATLAS uses deep cinematic pitch; NOVA uses smooth natural pitch — both honor user pitch offset.
        val basePitch = if (isNova) {
            1.04f + prefs.voicePitchOffset
        } else {
            (1.05f - (prefs.voiceDeepness / 100f) * 0.47f) + prefs.voicePitchOffset
        }
        tts.setPitch(basePitch.coerceIn(0.52f, 1.35f))
        tts.setSpeechRate(prefs.speechSpeed.coerceIn(0.65f, 1.35f))
    }

    private fun speakWithDoomDsp(text: String, language: NovexLanguage, profileKey: String, onComplete: () -> Unit) {
        val isNova = profileKey == "nova"
        val action = {
            val tts = textToSpeech
            if (tts == null || !ttsReady) {
                onComplete()
            } else {
                configureTtsForLanguage(tts, language, profileKey)
                val rawFile = File(context.cacheDir, "novex_raw_${System.currentTimeMillis()}.wav")
                val procFile = File(context.cacheDir, "novex_doom_${System.currentTimeMillis()}.wav")
                currentUtteranceFile = rawFile
                val uttId = "synth_${UUID.randomUUID()}"

                val params = Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, (prefs.voiceVolume / 100f).coerceIn(0f, 1f))
                }

                pendingSynthComplete = {
                    dspJob = scope.launch {
                        val processedAndEnv = withContext(Dispatchers.IO) {
                            runCatching {
                                if (!rawFile.exists() || rawFile.length() < 44L) return@runCatching null
                                val rawBytes = rawFile.readBytes()
                                val cfg = if (isNova) {
                                    // NOVA: lighter clarity processing without heavy dark bass saturation
                                    DoomAudioProcessor.Config(
                                        deepness = 18,
                                        bass = 20,
                                        volume = prefs.voiceVolume,
                                        enabled = true
                                    )
                                } else {
                                    // ATLAS: full deep cinematic DSP
                                    DoomAudioProcessor.Config(
                                        deepness = prefs.voiceDeepness,
                                        bass = prefs.voiceBass,
                                        volume = prefs.voiceVolume,
                                        enabled = true
                                    )
                                }
                                val out = DoomAudioProcessor.processWavBytes(rawBytes, cfg) ?: return@runCatching null
                                val env = DoomAudioProcessor.extractEnvelope(out, windowMs = 45)
                                out to env
                            }.getOrNull()
                        }
                        rawFile.delete()

                        if (processedAndEnv == null) {
                            speakDirectTts(text, language, profileKey, onComplete)
                        } else {
                            val (processedBytes, envelope) = processedAndEnv
                            val wrote = runCatching {
                                procFile.writeBytes(processedBytes)
                                true
                            }.getOrDefault(false)
                            if (!wrote) {
                                speakDirectTts(text, language, profileKey, onComplete)
                            } else {
                                currentUtteranceFile = procFile
                                playProcessedWav(procFile, envelope, onComplete)
                            }
                        }
                    }
                }

                pendingSynthError = {
                    rawFile.delete()
                    speakDirectTts(text, language, profileKey, onComplete)
                }

                val rc = runCatching {
                    tts.synthesizeToFile(text, params, rawFile, uttId)
                }.getOrDefault(TextToSpeech.ERROR)

                if (rc != TextToSpeech.SUCCESS) {
                    pendingSynthComplete = null
                    pendingSynthError = null
                    rawFile.delete()
                    speakDirectTts(text, language, profileKey, onComplete)
                }
            }
        }

        mainHandler.post {
            if (ttsReady) action() else {
                pendingSpeak = action
                mainHandler.postDelayed({
                    if (!ttsReady && pendingSpeak === action) {
                        pendingSpeak = null
                        onComplete()
                    }
                }, 2000L)
            }
        }
    }

    private fun playProcessedWav(file: File, envelope: FloatArray, onComplete: () -> Unit) {
        mainHandler.post {
            stopMediaPlayer()
            runCatching {
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(file.absolutePath)
                    val vol = (prefs.voiceVolume / 100f).coerceIn(0f, 1f)
                    setVolume(vol, vol)
                    setOnCompletionListener { mp ->
                        amplitudeJob?.cancel()
                        amplitudeJob = null
                        onRmsLevel(0f)
                        mp.release()
                        if (mediaPlayer === mp) mediaPlayer = null
                        file.delete()
                        onComplete()
                    }
                    setOnErrorListener { mp, _, _ ->
                        amplitudeJob?.cancel()
                        amplitudeJob = null
                        onRmsLevel(0f)
                        mp.release()
                        if (mediaPlayer === mp) mediaPlayer = null
                        file.delete()
                        onComplete()
                        true
                    }
                    prepare()
                    start()
                }
                mediaPlayer = player

                // Emit real PCM amplitude envelope frames synchronized to playback position
                if (envelope.isNotEmpty()) {
                    amplitudeJob?.cancel()
                    amplitudeJob = scope.launch {
                        while (isActive && mediaPlayer === player) {
                            val posMs = runCatching { if (player.isPlaying) player.currentPosition else -1 }.getOrDefault(-1)
                            if (posMs < 0) break
                            val idx = (posMs / 45).coerceIn(0, envelope.lastIndex)
                            onRmsLevel(envelope[idx])
                            delay(45L)
                        }
                        onRmsLevel(0f)
                    }
                }
            }.onFailure {
                file.delete()
                onComplete()
            }
        }
    }

    private fun stopMediaPlayer() {
        runCatching {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        mediaPlayer = null
    }

    private fun speakDirectTts(text: String, language: NovexLanguage, profileKey: String, onComplete: () -> Unit) {
        val action = {
            val tts = textToSpeech
            if (tts == null || !ttsReady) {
                onComplete()
            } else {
                configureTtsForLanguage(tts, language, profileKey)
                val params = Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, (prefs.voiceVolume / 100f).coerceIn(0f, 1f))
                }
                val utteranceId = UUID.randomUUID().toString()
                pendingFinishCallback = onComplete
                val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                if (result == TextToSpeech.ERROR) {
                    pendingFinishCallback = null
                    onComplete()
                }
            }
        }

        mainHandler.post {
            if (ttsReady) {
                action()
            } else {
                pendingSpeak = action
                mainHandler.postDelayed({
                    if (!ttsReady && pendingSpeak === action) {
                        pendingSpeak = null
                        onComplete()
                    }
                }, 2000L)
            }
        }
    }

    private var pendingFinishCallback: (() -> Unit)? = null

    private fun finishSpeaking() {
        val cb = pendingFinishCallback
        pendingFinishCallback = null
        if (cb != null) {
            cb()
        } else {
            isSpeaking = false
            onSpeakingStateChanged(false)
            onRmsLevel(0f)
            if (continuousEnabled && !isPausedForProcessing) {
                scheduleRestart(300L)
            }
        }
    }

    fun startAlarmLoop() {
        if (!prefs.codeBlackSoundEnabled) return
        stopAlarmLoop()
        alarmJob = scope.launch(Dispatchers.Default) {
            val tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 65) }.getOrNull()
            try {
                while (isActive) {
                    runCatching { tone?.startTone(ToneGenerator.TONE_SUP_ERROR, 260) }
                    delay(450L)
                    runCatching { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 220) }
                    delay(750L)
                }
            } finally {
                runCatching { tone?.release() }
            }
        }
    }

    fun stopAlarmLoop() {
        alarmJob?.cancel()
        alarmJob = null
    }

    private fun startRecognitionInternal() {
        if (!continuousEnabled || isSpeaking || isPausedForProcessing) return
        if (!hasMicrophonePermission()) {
            onVoiceError("Microphone permission required.")
            onListeningStateChanged(false)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onVoiceError("Speech recognition unavailable on this device. Use text input.")
            onListeningStateChanged(false)
            return
        }

        cancelScheduledRestart()
        destroyRecognizer()

        val recognizer = runCatching {
            SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
        }.getOrNull() ?: return

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
                consecutiveErrors = 0
                onListeningStateChanged(true)
            }

            override fun onBeginningOfSpeech() {
                onListeningStateChanged(true)
            }

            override fun onRmsChanged(rmsdB: Float) {
                val sensitivityScale = 0.5f + (prefs.voiceSensitivity / 10f)
                val normalized = (((rmsdB + 2f) / 12f) * sensitivityScale).coerceIn(0f, 1f)
                onRmsLevel(normalized)
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                onRmsLevel(0f)
            }

            override fun onError(error: Int) {
                isListening = false
                onListeningStateChanged(false)
                onRmsLevel(0f)

                if (!continuousEnabled || isSpeaking || isPausedForProcessing) return

                consecutiveErrors++
                val delayMs = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 260L
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 650L
                    SpeechRecognizer.ERROR_AUDIO,
                    SpeechRecognizer.ERROR_CLIENT -> 900L
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 2000L
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        onVoiceError("Microphone permission denied.")
                        continuousEnabled = false
                        return
                    }
                    else -> (500L * consecutiveErrors.coerceAtMost(6))
                }
                scheduleRestart(delayMs)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                onListeningStateChanged(false)
                onRmsLevel(0f)
                val spoken = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (spoken.isNotEmpty()) {
                    consecutiveErrors = 0
                    onTranscriptFinal(spoken)
                } else if (continuousEnabled && !isSpeaking && !isPausedForProcessing) {
                    scheduleRestart(250L)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotEmpty()) {
                    onTranscriptPartial(partial)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val langTag = when (prefs.languageMode) {
            "ne" -> "ne-NP"
            "en" -> "en-US"
            else -> Locale.getDefault().toLanguageTag().ifBlank { "en-US" }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
        }

        speechRecognizer = recognizer
        runCatching {
            recognizer.startListening(intent)
        }.onFailure {
            scheduleRestart(1200L)
        }
    }

    private fun stopRecognitionInternal() {
        cancelScheduledRestart()
        isListening = false
        onListeningStateChanged(false)
        destroyRecognizer()
    }

    private fun destroyRecognizer() {
        speechRecognizer?.let { rec ->
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
        speechRecognizer = null
    }

    private fun scheduleRestart(delayMs: Long) {
        cancelScheduledRestart()
        val runnable = Runnable {
            if (continuousEnabled && !isSpeaking && !isPausedForProcessing) {
                startRecognitionInternal()
            }
        }
        restartRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelScheduledRestart() {
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        restartRunnable = null
    }

    fun shutdown() {
        stopAll()
        mainHandler.post {
            runCatching { textToSpeech?.shutdown() }
            textToSpeech = null
        }
    }
}
