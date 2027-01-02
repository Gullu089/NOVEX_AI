package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores sensitive API credentials encrypted at rest using Android Keystore AES-256-GCM
 * and persists non-sensitive NOVEX configuration flags in private SharedPreferences.
 */
class SecurePreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            val combined = ByteArray(1 + iv.size + cipherBytes.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrDefault("")
    }

    private fun decrypt(encoded: String?): String {
        if (encoded.isNullOrBlank()) return ""
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 2) return ""
            val ivLength = combined[0].toInt() and 0xFF
            if (combined.size <= 1 + ivLength) return ""
            val iv = combined.copyOfRange(1, 1 + ivLength)
            val cipherBytes = combined.copyOfRange(1 + ivLength, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        }.getOrDefault("")
    }

    // Encrypted API keys (OpenRouter AI Brain only — zero paid voice APIs)
    var openRouterApiKey: String
        get() = decrypt(prefs.getString(KEY_OPENROUTER_API_KEY, null))
        set(value) {
            prefs.edit().putString(KEY_OPENROUTER_API_KEY, encrypt(value.trim())).apply()
        }

    // OpenRouter AI Brain settings
    var openRouterEndpoint: String
        get() = prefs.getString(KEY_OPENROUTER_ENDPOINT, DEFAULT_OPENROUTER_ENDPOINT)
            ?: DEFAULT_OPENROUTER_ENDPOINT
        set(value) {
            val trimmed = value.trim().ifEmpty { DEFAULT_OPENROUTER_ENDPOINT }
            prefs.edit().putString(KEY_OPENROUTER_ENDPOINT, trimmed).apply()
        }

    var openRouterModel: String
        get() = prefs.getString(KEY_OPENROUTER_MODEL, DEFAULT_OPENROUTER_MODEL)
            ?: DEFAULT_OPENROUTER_MODEL
        set(value) {
            val trimmed = value.trim().ifEmpty { DEFAULT_OPENROUTER_MODEL }
            prefs.edit().putString(KEY_OPENROUTER_MODEL, trimmed).apply()
        }

    // Dual Voice Profiles: "atlas" (deep male cinematic) or "nova" (natural female AI)
    var voiceProfile: String
        get() = prefs.getString(KEY_VOICE_PROFILE, "atlas")?.takeIf { it == "nova" } ?: "atlas"
        set(value) {
            prefs.edit().putString(KEY_VOICE_PROFILE, if (value == "nova") "nova" else "atlas").apply()
        }

    var voicePitchOffset: Float
        get() = prefs.getFloat(KEY_VOICE_PITCH_OFFSET, 0f).coerceIn(-0.25f, 0.25f)
        set(value) {
            prefs.edit().putFloat(KEY_VOICE_PITCH_OFFSET, value.coerceIn(-0.25f, 0.25f)).apply()
        }

    // DOOM-Inspired Cinematic Local Voice Settings (no paid API required)
    var voiceDeepness: Int
        get() = prefs.getInt(KEY_VOICE_DEEPNESS, 75).coerceIn(0, 100)
        set(value) {
            prefs.edit().putInt(KEY_VOICE_DEEPNESS, value.coerceIn(0, 100)).apply()
        }

    var voiceBass: Int
        get() = prefs.getInt(KEY_VOICE_BASS, 70).coerceIn(0, 100)
        set(value) {
            prefs.edit().putInt(KEY_VOICE_BASS, value.coerceIn(0, 100)).apply()
        }

    var speechSpeed: Float
        get() = prefs.getFloat(KEY_SPEECH_SPEED, 0.92f).coerceIn(0.65f, 1.35f)
        set(value) {
            prefs.edit().putFloat(KEY_SPEECH_SPEED, value.coerceIn(0.65f, 1.35f)).apply()
        }

    var voiceVolume: Int
        get() = prefs.getInt(KEY_VOICE_VOLUME, 92).coerceIn(0, 100)
        set(value) {
            prefs.edit().putInt(KEY_VOICE_VOLUME, value.coerceIn(0, 100)).apply()
        }

    var cinematicFxEnabled: Boolean
        get() = prefs.getBoolean(KEY_CINEMATIC_FX, true)
        set(value) {
            prefs.edit().putBoolean(KEY_CINEMATIC_FX, value).apply()
        }

    // Language: "auto", "en", "ne"
    var languageMode: String
        get() = prefs.getString(KEY_LANGUAGE_MODE, "auto") ?: "auto"
        set(value) {
            prefs.edit().putString(KEY_LANGUAGE_MODE, if (value in setOf("auto", "en", "ne")) value else "auto").apply()
        }

    // User profile & memory flags
    var userName: String
        get() = prefs.getString(KEY_USER_NAME, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_USER_NAME, value.trim().take(64)).apply()
        }

    var memoryEnabled: Boolean
        get() = prefs.getBoolean(KEY_MEMORY_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_MEMORY_ENABLED, value).apply()
        }

    // Weather & Location
    var weatherUnit: String
        get() = prefs.getString(KEY_WEATHER_UNIT, "C") ?: "C" // "C" or "F"
        set(value) {
            prefs.edit().putString(KEY_WEATHER_UNIT, if (value == "F") "F" else "C").apply()
        }

    var weatherAutoRefreshMinutes: Int
        get() = prefs.getInt(KEY_WEATHER_REFRESH_MIN, 15).coerceIn(5, 120)
        set(value) {
            prefs.edit().putInt(KEY_WEATHER_REFRESH_MIN, value.coerceIn(5, 120)).apply()
        }

    // Voice sensitivity (1..10) & continuous listening
    var voiceSensitivity: Int
        get() = prefs.getInt(KEY_VOICE_SENSITIVITY, 7).coerceIn(1, 10)
        set(value) {
            prefs.edit().putInt(KEY_VOICE_SENSITIVITY, value.coerceIn(1, 10)).apply()
        }

    var autoStartListeningOnPowerOn: Boolean
        get() = prefs.getBoolean(KEY_AUTO_LISTEN, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_LISTEN, value).apply()
        }

    // Theme: "amber_classic", "solar_gold", "ember_deep"
    var hudTheme: String
        get() = prefs.getString(KEY_HUD_THEME, "amber_classic") ?: "amber_classic"
        set(value) {
            prefs.edit().putString(KEY_HUD_THEME, value).apply()
        }

    // Code Black
    var codeBlackSoundEnabled: Boolean
        get() = prefs.getBoolean(KEY_CODE_BLACK_SOUND, true)
        set(value) {
            prefs.edit().putBoolean(KEY_CODE_BLACK_SOUND, value).apply()
        }

    var codeBlackActive: Boolean
        get() = prefs.getBoolean(KEY_CODE_BLACK_ACTIVE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_CODE_BLACK_ACTIVE, value).apply()
        }

    // Notifications & power
    var wakeLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_WAKE_LOCK, true)
        set(value) {
            prefs.edit().putBoolean(KEY_WAKE_LOCK, value).apply()
        }

    fun maskKey(key: String): String {
        if (key.isBlank()) return ""
        return if (key.length <= 6) "••••••" else "••••••${key.takeLast(4)}"
    }

    companion object {
        private const val PREFS_NAME = "novex_secure_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "novex_master_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        const val DEFAULT_OPENROUTER_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
        const val DEFAULT_OPENROUTER_MODEL = "openai/gpt-4o-mini"

        private const val KEY_OPENROUTER_API_KEY = "enc_openrouter_api_key"
        private const val KEY_OPENROUTER_ENDPOINT = "openrouter_endpoint"
        private const val KEY_OPENROUTER_MODEL = "openrouter_model"
        private const val KEY_VOICE_PROFILE = "voice_profile"
        private const val KEY_VOICE_PITCH_OFFSET = "voice_pitch_offset"
        private const val KEY_VOICE_DEEPNESS = "voice_deepness"
        private const val KEY_VOICE_BASS = "voice_bass"
        private const val KEY_SPEECH_SPEED = "speech_speed"
        private const val KEY_VOICE_VOLUME = "voice_volume"
        private const val KEY_CINEMATIC_FX = "cinematic_fx_enabled"
        private const val KEY_LANGUAGE_MODE = "language_mode"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_MEMORY_ENABLED = "memory_enabled"
        private const val KEY_WEATHER_UNIT = "weather_unit"
        private const val KEY_WEATHER_REFRESH_MIN = "weather_refresh_min"
        private const val KEY_VOICE_SENSITIVITY = "voice_sensitivity"
        private const val KEY_AUTO_LISTEN = "auto_listen"
        private const val KEY_HUD_THEME = "hud_theme"
        private const val KEY_CODE_BLACK_SOUND = "code_black_sound"
        private const val KEY_CODE_BLACK_ACTIVE = "code_black_active"
        private const val KEY_WAKE_LOCK = "wake_lock"
    }
}
