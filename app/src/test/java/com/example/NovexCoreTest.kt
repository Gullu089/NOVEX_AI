package com.example

import com.example.util.CodeBlackTapGuard
import com.example.util.LanguageAndCommandParser
import com.example.util.NovexCommand
import com.example.util.NovexLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
