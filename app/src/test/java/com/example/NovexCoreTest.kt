package com.example

import com.example.audio.DoomAudioProcessor
import com.example.util.CodeBlackTapGuard
import com.example.util.LanguageAndCommandParser
import com.example.util.NovexCommand
import com.example.util.NovexLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class NovexCoreTest {

    @Test
    fun languageDetection_handlesEnglishAndNepaliOnly() {
        assertEquals(NovexLanguage.ENGLISH, LanguageAndCommandParser.detectLanguage("Hello NOVEX, how are you?"))
        assertEquals(NovexLanguage.NEPALI, LanguageAndCommandParser.detectLanguage("नमस्ते नोभेक्स, आज मौसम कस्तो छ?"))
        assertEquals(NovexLanguage.NEPALI, LanguageAndCommandParser.detectLanguage("Namaste sanchai chha?"))
        assertEquals(NovexLanguage.NEPALI, LanguageAndCommandParser.detectLanguage("youtube khola"))
        assertEquals(NovexLanguage.ENGLISH, LanguageAndCommandParser.detectLanguage("नमस्ते", configuredMode = "en"))
        assertEquals(NovexLanguage.NEPALI, LanguageAndCommandParser.detectLanguage("Hello", configuredMode = "ne"))
    }

    @Test
    fun commandParser_matchesCodeBlackPowerOffAndApps() {
        assertTrue(LanguageAndCommandParser.parseCommand("NOVEX ACTIVATE CODE BLACK") is NovexCommand.ActivateCodeBlack)
        assertTrue(LanguageAndCommandParser.parseCommand("novex, activate code black!") is NovexCommand.ActivateCodeBlack)
        assertTrue(LanguageAndCommandParser.parseCommand("NOVEX POWER OFF") is NovexCommand.PowerOff)

        val yt = LanguageAndCommandParser.parseCommand("Open YouTube")
        assertTrue(yt is NovexCommand.OpenApp && yt.appKey == "youtube")

        val ytNepali = LanguageAndCommandParser.parseCommand("youtube khola")
        assertTrue(ytNepali is NovexCommand.OpenApp && ytNepali.appKey == "youtube")

        val ig = LanguageAndCommandParser.parseCommand("launch instagram")
        assertTrue(ig is NovexCommand.OpenApp && ig.appKey == "instagram")

        val maps = LanguageAndCommandParser.parseCommand("open google maps")
        assertTrue(maps is NovexCommand.OpenApp && maps.appKey == "maps")

        val search = LanguageAndCommandParser.parseCommand("search google for Kotlin coroutines")
        assertTrue(search is NovexCommand.SearchGoogle && search.query == "Kotlin coroutines")

        val mem = LanguageAndCommandParser.parseCommand("Remember that I prefer dark themes")
        assertTrue(mem is NovexCommand.SaveMemory && mem.content == "I prefer dark themes")
    }

    @Test
    fun codeBlackTapGuard_requiresFourTapsWithinThreeSeconds() {
        val guard = CodeBlackTapGuard(requiredTaps = 4, windowMs = 3000L)

        // 3 taps inside window must NOT deactivate
        assertFalse(guard.registerCornerTap(1000L).deactivated)
        assertFalse(guard.registerCornerTap(1500L).deactivated)
        val third = guard.registerCornerTap(2000L)
        assertFalse(third.deactivated)
        assertEquals(3, third.tapCount)

        // Wait more than 3s -> old taps expire, counter resets to 1
        val afterTimeout = guard.registerCornerTap(5500L)
        assertFalse(afterTimeout.deactivated)
        assertEquals(1, afterTimeout.tapCount)

        // Now complete 4 taps strictly inside 3000ms
        assertFalse(guard.registerCornerTap(6000L).deactivated)
        assertFalse(guard.registerCornerTap(6500L).deactivated)
        val fourth = guard.registerCornerTap(7200L)
        assertTrue(fourth.deactivated)
        assertEquals(4, fourth.tapCount)
    }

    @Test
    fun doomAudioProcessor_processesValidWavAndHandlesFallbacks() {
        val sampleRate = 16000
        val frames = 1600
        val dataSize = frames * 2
        val wav = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray(Charsets.US_ASCII))
        wav.putInt(36 + dataSize)
        wav.put("WAVE".toByteArray(Charsets.US_ASCII))
        wav.put("fmt ".toByteArray(Charsets.US_ASCII))
        wav.putInt(16)
        wav.putShort(1) // PCM
        wav.putShort(1) // mono
        wav.putInt(sampleRate)
        wav.putInt(sampleRate * 2)
        wav.putShort(2) // block align
        wav.putShort(16) // bits per sample
        wav.put("data".toByteArray(Charsets.US_ASCII))
        wav.putInt(dataSize)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 180.0 * i / sampleRate) * 14000.0).toInt().toShort()
            wav.putShort(s)
        }
        val raw = wav.array()

        // Processing enabled returns valid same-length WAV with non-zero shaped samples
        val processed = DoomAudioProcessor.processWavBytes(
            raw,
            DoomAudioProcessor.Config(deepness = 80, bass = 75, volume = 90, enabled = true)
        )
        assertNotNull(processed)
        assertEquals(raw.size, processed!!.size)
        assertEquals('R'.code.toByte(), processed[0])
        assertFalse(raw.contentEquals(processed))

        // Disabled returns exact same array untouched
        val bypass = DoomAudioProcessor.processWavBytes(raw, DoomAudioProcessor.Config(enabled = false))
        assertSame(raw, bypass)

        // Invalid / truncated bytes gracefully return null
        assertNull(DoomAudioProcessor.processWavBytes(ByteArray(10), DoomAudioProcessor.Config(enabled = true)))
        assertNull(DoomAudioProcessor.processWavBytes("NOT_A_WAV_FILE_HEADER_LONG_ENOUGH_0000000000000".toByteArray(), DoomAudioProcessor.Config(enabled = true)))
    }

    @Test
    fun doomAudioProcessor_extractEnvelopeReturnsNormalizedAmplitudes() {
        val sampleRate = 16000
        val frames = 3200 // 200ms
        val dataSize = frames * 2
        val wav = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray(Charsets.US_ASCII))
        wav.putInt(36 + dataSize)
        wav.put("WAVE".toByteArray(Charsets.US_ASCII))
        wav.put("fmt ".toByteArray(Charsets.US_ASCII))
        wav.putInt(16)
        wav.putShort(1)
        wav.putShort(1)
        wav.putInt(sampleRate)
        wav.putInt(sampleRate * 2)
        wav.putShort(2)
        wav.putShort(16)
        wav.put("data".toByteArray(Charsets.US_ASCII))
        wav.putInt(dataSize)
        for (i in 0 until frames) {
            val s = if (i < frames / 2) 0.toShort() else (sin(2.0 * PI * 220.0 * i / sampleRate) * 20000.0).toInt().toShort()
            wav.putShort(s)
        }
        val env = DoomAudioProcessor.extractEnvelope(wav.array(), windowMs = 50)
        assertTrue(env.size >= 4)
        assertEquals(0f, env.first(), 0.01f)
        assertTrue(env.last() > 0.2f && env.last() <= 1.0f)
        assertEquals(0, DoomAudioProcessor.extractEnvelope(ByteArray(8)).size)
    }
}
