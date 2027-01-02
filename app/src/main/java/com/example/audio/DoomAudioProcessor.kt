package com.example.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tanh

/**
 * Pure Kotlin PCM WAV DSP processor mirroring the Web Audio DOOM-inspired cinematic chain:
 *   1. Low-frequency EQ enhancement (low-shelf around 115 Hz)
 *   2. Subtle intelligibility clarity boost
 *   3. Soft harmonic saturation (tanh curve)
 *   4. Dynamic compression (fast attack, smooth release)
 *   5. Very subtle dark cinematic reverb (damped short delay taps)
 *   6. Master volume & soft limiter
 *
 * Zero external dependencies, zero paid APIs.
 */
object DoomAudioProcessor {

    data class Config(
        val deepness: Int = 75,     // 0..100
        val bass: Int = 70,         // 0..100
        val volume: Int = 92,       // 0..100
        val enabled: Boolean = true
    )

    fun processWavBytes(rawWav: ByteArray, config: Config): ByteArray? {
        if (!config.enabled) return rawWav
        if (rawWav.size < 44) return null

        val buf = ByteBuffer.wrap(rawWav).order(ByteOrder.LITTLE_ENDIAN)
        if (rawWav[0] != 'R'.code.toByte() || rawWav[1] != 'I'.code.toByte() ||
            rawWav[2] != 'F'.code.toByte() || rawWav[3] != 'F'.code.toByte()
        ) {
            return null
        }

        // Parse WAV chunks safely (supports extra metadata chunks before "data")
        var pos = 12
        var channels = 1
        var sampleRate = 22050
        var bitsPerSample = 16
        var dataOffset = -1
        var dataLength = 0

        while (pos + 8 <= rawWav.size) {
            val chunkId = String(rawWav, pos, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(pos + 4)
            if (chunkSize < 0) return null
            val payloadStart = pos + 8
            if (chunkId == "fmt " && chunkSize >= 16 && payloadStart + 16 <= rawWav.size) {
                val audioFormat = buf.getShort(payloadStart).toInt() and 0xFFFF
                if (audioFormat != 1) return null // PCM only
                channels = (buf.getShort(payloadStart + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                sampleRate = buf.getInt(payloadStart + 4).coerceAtLeast(8000)
                bitsPerSample = buf.getShort(payloadStart + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOffset = payloadStart
                dataLength = chunkSize.coerceAtMost(rawWav.size - payloadStart)
                break
            }
            val padded = chunkSize + (chunkSize and 1)
            pos = payloadStart + padded
        }

        if (dataOffset < 0 || bitsPerSample != 16 || dataLength < 4) return null

        val totalSamples = dataLength / 2
        val frames = totalSamples / channels
        if (frames <= 0) return null

        // Convert to mono/multi-channel float buffer in -1..1
        val samples = FloatArray(totalSamples)
        for (i in 0 until totalSamples) {
            val s = buf.getShort(dataOffset + i * 2)
            samples[i] = s / 32768f
        }

        val bassNorm = config.bass.coerceIn(0, 100) / 100f
        val deepNorm = config.deepness.coerceIn(0, 100) / 100f
        val volGain = (config.volume.coerceIn(0, 100) / 100f)

        // Coefficients for low-pass split (~130 Hz) to apply low-frequency EQ boost
        val lpAlpha = (1.0 - exp(-2.0 * PI * 130.0 / sampleRate)).toFloat()
        val bassBoost = bassNorm * 1.15f
        val presenceGain = 0.22f
        val drive = 1.15f + bassNorm * 0.85f
        val normTanh = tanh(drive.toDouble()).toFloat().coerceAtLeast(0.01f)

        // Compressor constants
        val attackCoeff = exp(-1.0 / (0.008 * sampleRate)).toFloat()
        val releaseCoeff = exp(-1.0 / (0.18 * sampleRate)).toFloat()
        val threshold = 0.16f
        val ratio = 4.2f

        // Subtle dark cinematic reverb (two damped short delay lines)
        val delay1 = (sampleRate * 0.043).toInt().coerceAtLeast(1)
        val delay2 = (sampleRate * 0.079).toInt().coerceAtLeast(1)
        val ring1 = FloatArray(delay1)
        val ring2 = FloatArray(delay2)
        var rIdx1 = 0
        var rIdx2 = 0
        var damp1 = 0f
        var damp2 = 0f
        val wetMix = 0.07f + deepNorm * 0.055f

        var lowState = 0f
        var prevIn = 0f
        var env = 0f

        val outBytes = rawWav.copyOf()
        val outBuf = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)

        for (f in 0 until frames) {
            val baseIdx = f * channels
            // Compute average sample for mono envelope/reverb analysis
            var x = 0f
            for (c in 0 until channels) x += samples[baseIdx + c]
            x /= channels

            // 1. Low-frequency EQ enhancement + subtle high-mid clarity edge
            lowState += lpAlpha * (x - lowState)
            val highEdge = x - prevIn
            prevIn = x
            var y = x + lowState * bassBoost + highEdge * presenceGain

            // 2. Subtle soft saturation
            y = tanh((y * drive).toDouble()).toFloat() / normTanh

            // 3. Dynamic compression
            val mag = abs(y)
            env = if (mag > env) {
                attackCoeff * env + (1f - attackCoeff) * mag
            } else {
                releaseCoeff * env + (1f - releaseCoeff) * mag
            }
            if (env > threshold) {
                val over = env / threshold
                val target = threshold * (1f + (over - 1f) / ratio)
                val compGain = (target / env).coerceIn(0.25f, 1.0f)
                y *= compGain
            }

            // 4. Very subtle dark cinematic reverb
            val fb1 = ring1[rIdx1]
            val fb2 = ring2[rIdx2]
            damp1 = damp1 * 0.58f + fb1 * 0.42f
            damp2 = damp2 * 0.62f + fb2 * 0.38f
            val revSample = (damp1 + damp2) * 0.5f
            ring1[rIdx1] = (y + damp1 * 0.28f).coerceIn(-1f, 1f)
            ring2[rIdx2] = (y + damp2 * 0.24f).coerceIn(-1f, 1f)
            rIdx1 = (rIdx1 + 1) % delay1
            rIdx2 = (rIdx2 + 1) % delay2

            val mixed = ((y * (1f - wetMix * 0.4f) + revSample * wetMix) * 1.18f * volGain)
            // Soft limiter to guarantee zero harsh digital clipping
            val limited = tanh(mixed.toDouble()).toFloat().coerceIn(-0.98f, 0.98f)
            val pcm16 = (limited * 32767f).toInt().coerceIn(-32768, 32767).toShort()

            for (c in 0 until channels) {
                outBuf.putShort(dataOffset + (baseIdx + c) * 2, pcm16)
            }
        }

        return outBytes
    }

    /**
     * Extracts normalized 0..1 RMS amplitude windows from a 16-bit PCM WAV buffer
     * so speaking animations synchronize to actual audio playback amplitude.
     */
    fun extractEnvelope(wavBytes: ByteArray, windowMs: Int = 45): FloatArray {
        if (wavBytes.size < 44) return FloatArray(0)
        val buf = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        if (wavBytes[0] != 'R'.code.toByte() || wavBytes[1] != 'I'.code.toByte()) return FloatArray(0)
        var pos = 12
        var channels = 1
        var sampleRate = 22050
        var bitsPerSample = 16
        var dataOffset = -1
        var dataLength = 0
        while (pos + 8 <= wavBytes.size) {
            val chunkId = String(wavBytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(pos + 4)
            if (chunkSize < 0) return FloatArray(0)
            val payloadStart = pos + 8
            if (chunkId == "fmt " && chunkSize >= 16 && payloadStart + 16 <= wavBytes.size) {
                channels = (buf.getShort(payloadStart + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                sampleRate = buf.getInt(payloadStart + 4).coerceAtLeast(8000)
                bitsPerSample = buf.getShort(payloadStart + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOffset = payloadStart
                dataLength = chunkSize.coerceAtMost(wavBytes.size - payloadStart)
                break
            }
            pos = payloadStart + chunkSize + (chunkSize and 1)
        }
        if (dataOffset < 0 || bitsPerSample != 16 || dataLength < 4) return FloatArray(0)
        val totalFrames = (dataLength / 2) / channels
        val framesPerWindow = ((sampleRate * windowMs) / 1000).coerceAtLeast(1)
        val windows = (totalFrames + framesPerWindow - 1) / framesPerWindow
        val env = FloatArray(windows)
        for (w in 0 until windows) {
            val startF = w * framesPerWindow
            val endF = (startF + framesPerWindow).coerceAtMost(totalFrames)
            var sumSq = 0.0
            var count = 0
            for (f in startF until endF) {
                val sample = buf.getShort(dataOffset + f * channels * 2) / 32768.0
                sumSq += sample * sample
                count++
            }
            val rms = if (count > 0) kotlin.math.sqrt(sumSq / count).toFloat() else 0f
            env[w] = (rms * 3.8f).coerceIn(0f, 1f)
        }
        return env
    }
}
