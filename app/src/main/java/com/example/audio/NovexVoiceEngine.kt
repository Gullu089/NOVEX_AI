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
    private val onVoiceProfileUpdated: (String) -> Unit = {}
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

    private var selectedEnglishVoice: Voice? = null
    private var selectedNepaliVoice: Voice? = null
    var selectedVoiceSummary: String = "Detecting local voices…"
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
            selectedEnglishVoice = null
            selectedNepaliVoice = null
            selectedVoiceSummary = "System default voice (no voice list exposed)"
            onVoiceProfileUpdated(selectedVoiceSummary)
            return
        }

        val maleHints = Regex("(male|man|baritone|bass|deep|iob|iom|iol|gbd|gbb|sfg|tpf|tpd|rishi|prabhat|david|daniel|george|mark|arthur|adam|alex)", RegexOption.IGNORE_CASE)
        val femaleHints = Regex("(female|woman|girl|samantha|victoria|heera|neerja|kalpana|swara|tpc|iog|iof|gbc|gba)", RegexOption.IGNORE_CASE)

        fun scoreEnglish(v: Voice): Int {
            val lang = v.locale?.toLanguageTag()?.lowercase(Locale.ROOT).orEmpty()
            if (!lang.startsWith("en")) return -1000
            var score = if (lang.startsWith("en-us") || lang.startsWith("en-gb")) 30 else 20
            if (!v.isNetworkConnectionRequired) score += 12
            if (maleHints.containsMatchIn(v.name)) score += 26
            if (femaleHints.containsMatchIn(v.name)) score -= 22
            if (v.quality >= Voice.QUALITY_HIGH) score += 6
            return score
        }

        fun scoreNepali(v: Voice): Int {
            val lang = v.locale?.toLanguageTag()?.lowercase(Locale.ROOT).orEmpty()
            var score = when {
                lang.startsWith("ne") -> 50
                lang.startsWith("hi") -> 22
                else -> return -1000
            }
            if (!v.isNetworkConnectionRequired) score += 10
            if (maleHints.containsMatchIn(v.name)) score += 12
            return score
        }

        selectedEnglishVoice = voices
            .map { it to scoreEnglish(it) }
            .filter { it.second > -500 }
            .maxByOrNull { it.second }
            ?.first

        selectedNepaliVoice = voices
            .map { it to scoreNepali(it) }
            .filter { it.second > -500 }
            .maxByOrNull { it.second }
            ?.first

        selectedVoiceSummary = if (selectedEnglishVoice != null) {
            val v = selectedEnglishVoice!!
            val heuristicHit = maleHints.containsMatchIn(v.name)
            if (heuristicHit) {
                "${v.name} (male-leaning heuristic — not guaranteed)"
            } else {
                "${v.name} (system English voice — gender unverified)"
            }
        } else {
            "System default English voice"
        }
        onVoiceProfileUpdated(selectedVoiceSummary)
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

        // Stop any active speech immediately before starting the new utterance
        stopSpeechOnly()

        mainHandler.post {
            stopRecognitionInternal()
            isSpeaking = true
            onSpeakingStateChanged(true)
        }

        val finishCallback = {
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
            speakWithDoomDsp(cleaned, language, finishCallback)
        } else {
            speakDirectTts(cleaned, language, finishCallback)
        }
    }

    private fun configureTtsForLanguage(tts: TextToSpeech, language: NovexLanguage) {
        if (language == NovexLanguage.NEPALI) {
            val neVoice = selectedNepaliVoice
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
            val enVoice = selectedEnglishVoice
            if (enVoice != null) {
                runCatching { tts.voice = enVoice }
            } else {
                tts.setLanguage(Locale.US)
            }
        }

        // Deepness (0..100) maps to deep commanding pitch (1.05..0.58) preserving intelligibility
        val pitch = (1.05f - (prefs.voiceDeepness / 100f) * 0.47f).coerceIn(0.52f, 1.15f)
        tts.setPitch(pitch)
        tts.setSpeechRate(prefs.speechSpeed.coerceIn(0.65f, 1.35f))
    }

    private fun speakWithDoomDsp(text: String, language: NovexLanguage, onComplete: () -> Unit) {
        val action = {
            val tts = textToSpeech
            if (tts == null || !ttsReady) {
                onComplete()
            } else {
                configureTtsForLanguage(tts, language)
                val rawFile = File(context.cacheDir, "novex_raw_${System.currentTimeMillis()}.wav")
                val procFile = File(context.cacheDir, "novex_doom_${System.currentTimeMillis()}.wav")
                currentUtteranceFile = rawFile
                val uttId = "synth_${UUID.randomUUID()}"

                val params = Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, (prefs.voiceVolume / 100f).coerceIn(0f, 1f))
                }

                pendingSynthComplete = {
                    dspJob = scope.launch {
                        val processedBytes = withContext(Dispatchers.IO) {
                            runCatching {
                                if (!rawFile.exists() || rawFile.length() < 44L) return@runCatching null
                                DoomAudioProcessor.processWavBytes(
                                    rawFile.readBytes(),
                                    DoomAudioProcessor.Config(
                                        deepness = prefs.voiceDeepness,
                                        bass = prefs.voiceBass,
                                        volume = prefs.voiceVolume,
                                        enabled = true
                                    )
                                )
                            }.getOrNull()
                        }
                        rawFile.delete()

                        if (processedBytes == null) {
                            // Graceful fallback to direct Android TTS
                            speakDirectTts(text, language, onComplete)
                        } else {
                            val wrote = runCatching {
                                procFile.writeBytes(processedBytes)
                                true
                            }.getOrDefault(false)
                            if (!wrote) {
                                speakDirectTts(text, language, onComplete)
                            } else {
                                currentUtteranceFile = procFile
                                playProcessedWav(procFile, onComplete)
                            }
                        }
                    }
                }

                pendingSynthError = {
                    rawFile.delete()
                    speakDirectTts(text, language, onComplete)
                }

                val rc = runCatching {
                    tts.synthesizeToFile(text, params, rawFile, uttId)
                }.getOrDefault(TextToSpeech.ERROR)

                if (rc != TextToSpeech.SUCCESS) {
                    pendingSynthComplete = null
                    pendingSynthError = null
                    rawFile.delete()
                    speakDirectTts(text, language, onComplete)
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

    private fun playProcessedWav(file: File, onComplete: () -> Unit) {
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
                        mp.release()
                        if (mediaPlayer === mp) mediaPlayer = null
                        file.delete()
                        onComplete()
                    }
                    setOnErrorListener { mp, _, _ ->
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

    private fun speakDirectTts(text: String, language: NovexLanguage, onComplete: () -> Unit) {
        val action = {
            val tts = textToSpeech
            if (tts == null || !ttsReady) {
                onComplete()
            } else {
                configureTtsForLanguage(tts, language)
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
