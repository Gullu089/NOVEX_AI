package com.example.audio

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.example.data.SecurePreferences
import com.example.network.ElevenLabsClient
import com.example.util.NovexLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

/**
 * Manages continuous voice recognition, VAD/amplitude metering, ElevenLabs speech synthesis,
 * native Android Text-to-Speech fallback (English & Nepali), and optional Code Black warning tone.
 * Guarantees NOVEX does not speak over active recognition loops by cleanly suspending the
 * recognizer while speaking and resuming immediately afterward.
 */
class NovexVoiceEngine(
    private val context: Context,
    private val prefs: SecurePreferences,
    private val elevenLabsClient: ElevenLabsClient,
    private val onTranscriptFinal: (String) -> Unit,
    private val onTranscriptPartial: (String) -> Unit,
    private val onRmsLevel: (Float) -> Unit,
    private val onSpeakingStateChanged: (Boolean) -> Unit,
    private val onListeningStateChanged: (Boolean) -> Unit,
    private val onVoiceError: (String) -> Unit
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady: Boolean = false
    private var pendingSpeak: (() -> Unit)? = null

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
    private var speakJob: Job? = null
    private var restartRunnable: Runnable? = null

    init {
        mainHandler.post {
            runCatching {
                textToSpeech = TextToSpeech(context.applicationContext, this)
            }
        }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post {
                        isSpeaking = true
                        onSpeakingStateChanged(true)
                    }
                }

                override fun onDone(utteranceId: String?) {
                    mainHandler.post { finishSpeaking() }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post { finishSpeaking() }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    mainHandler.post { finishSpeaking() }
                }
            })
            pendingSpeak?.let {
                pendingSpeak = null
                it.invoke()
            }
        }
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

    fun stopAll() {
        continuousEnabled = false
        isPausedForProcessing = false
        speakJob?.cancel()
        elevenLabsClient.stop()
        stopAlarmLoop()
        mainHandler.post {
            cancelScheduledRestart()
            runCatching { textToSpeech?.stop() }
            stopRecognitionInternal()
            isSpeaking = false
            onSpeakingStateChanged(false)
            onRmsLevel(0f)
        }
    }

    fun speak(text: String, language: NovexLanguage, resumeAfter: Boolean = true, onDone: (() -> Unit)? = null) {
        val cleaned = text
            .replace(Regex("```[\\s\\S]*?```"), "Code snippet ready on screen.")
            .replace(Regex("[*_#`]+"), "")
            .trim()
            .take(1500)

        if (cleaned.isEmpty()) {
            onDone?.invoke()
            if (resumeAfter && continuousEnabled) resumeListeningIfEnabled()
            return
        }

        speakJob?.cancel()
        elevenLabsClient.stop()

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

        val useElevenLabs = when (prefs.voiceProvider) {
            "android_tts" -> false
            "elevenlabs" -> prefs.elevenLabsApiKey.isNotBlank()
            else -> prefs.elevenLabsApiKey.isNotBlank()
        }

        if (useElevenLabs) {
            speakJob = scope.launch {
                val result = elevenLabsClient.synthesizeAndPlay(
                    apiKey = prefs.elevenLabsApiKey,
                    voiceId = prefs.elevenLabsVoiceId,
                    modelId = prefs.elevenLabsModel,
                    text = cleaned,
                    speed = prefs.speechSpeed,
                    stability = prefs.voiceStability,
                    style = prefs.voiceStyle,
                    onComplete = { finishCallback() }
                )
                if (result.isFailure) {
                    // Graceful fallback to native Android TTS
                    speakWithAndroidTts(cleaned, language, finishCallback)
                }
            }
        } else {
            speakWithAndroidTts(cleaned, language, finishCallback)
        }
    }

    private fun speakWithAndroidTts(text: String, language: NovexLanguage, onComplete: () -> Unit) {
        val action = {
            val tts = textToSpeech
            if (tts == null || !ttsReady) {
                onComplete()
            } else {
                val locale = if (language == NovexLanguage.NEPALI) {
                    val ne = Locale("ne", "NP")
                    val res = tts.setLanguage(ne)
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        val hi = Locale("hi", "IN")
                        val hiRes = tts.setLanguage(hi)
                        if (hiRes == TextToSpeech.LANG_MISSING_DATA || hiRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                            Locale.US
                        } else hi
                    } else ne
                } else {
                    Locale.US
                }
                tts.setLanguage(locale)
                tts.setSpeechRate(prefs.speechSpeed.coerceIn(0.65f, 1.45f))
                tts.setPitch(0.95f)
                val utteranceId = UUID.randomUUID().toString()
                pendingFinishCallback = onComplete
                val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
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
                // Safety timeout if TTS engine never initializes on device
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
                // Normalize RMS dB roughly into 0..1 scaled by user sensitivity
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
