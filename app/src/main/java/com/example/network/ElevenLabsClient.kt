package com.example.network

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * ElevenLabs Text-to-Speech API client. Synthesizes natural speech to a temporary cache file
 * and plays it via MediaPlayer with clean completion/stop control.
 */
class ElevenLabsClient(private val context: Context) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var mediaPlayer: MediaPlayer? = null

    suspend fun synthesizeAndPlay(
        apiKey: String,
        voiceId: String,
        modelId: String,
        text: String,
        speed: Float,
        stability: Float,
        style: Float,
        onComplete: () -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || voiceId.isBlank()) {
            return@withContext Result.failure(IllegalStateException("ElevenLabs API key or Voice ID missing"))
        }

        // Sanitize voiceId to alphanumeric characters to keep URL path strictly confined
        val safeVoiceId = voiceId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
        if (safeVoiceId.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Invalid Voice ID"))
        }

        // Trim ultra-long markdown responses for crisp spoken output
        val spokenText = text
            .replace(Regex("```[\\s\\S]*?```"), "Code block displayed on screen.")
            .replace(Regex("[*_#`]+"), "")
            .trim()
            .take(1200)

        if (spokenText.isEmpty()) {
            onComplete()
            return@withContext Result.success(Unit)
        }

        val url = "https://api.elevenlabs.io/v1/text-to-speech/$safeVoiceId"
        val voiceSettings = JSONObject()
            .put("stability", stability.coerceIn(0f, 1f).toDouble())
            .put("similarity_boost", 0.75)
            .put("style", style.coerceIn(0f, 1f).toDouble())
            .put("use_speaker_boost", true)
            .put("speed", speed.coerceIn(0.7f, 1.2f).toDouble())

        val payload = JSONObject()
            .put("text", spokenText)
            .put("model_id", modelId.ifBlank { "eleven_multilingual_v2" })
            .put("voice_settings", voiceSettings)

        val request = Request.Builder()
            .url(url)
            .header("xi-api-key", apiKey.trim())
            .header("Content-Type", "application/json")
            .header("Accept", "audio/mpeg")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        runCatching {
            val tempFile = File(context.cacheDir, "novex_tts_${System.currentTimeMillis()}.mp3")
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("ElevenLabs HTTP ${response.code}")
                }
                val bytes = response.body?.bytes() ?: error("Empty audio payload")
                if (bytes.isEmpty()) error("Empty audio payload")
                tempFile.writeBytes(bytes)
            }

            withContext(Dispatchers.Main) {
                stop()
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(tempFile.absolutePath)
                    setOnCompletionListener { mp ->
                        mp.release()
                        if (mediaPlayer === mp) mediaPlayer = null
                        tempFile.delete()
                        onComplete()
                    }
                    setOnErrorListener { mp, _, _ ->
                        mp.release()
                        if (mediaPlayer === mp) mediaPlayer = null
                        tempFile.delete()
                        onComplete()
                        true
                    }
                    prepare()
                    start()
                }
                mediaPlayer = player
            }
        }
    }

    fun stop() {
        runCatching {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        mediaPlayer = null
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
