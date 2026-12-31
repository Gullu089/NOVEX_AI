package com.example.util

import java.util.Locale

enum class NovexLanguage(val code: String, val displayName: String) {
    ENGLISH("en", "English"),
    NEPALI("ne", "Nepali")
}

sealed class NovexCommand {
    data object ActivateCodeBlack : NovexCommand()
    data object PowerOff : NovexCommand()
    data class OpenApp(val appKey: String, val displayName: String) : NovexCommand()
    data class OpenWebsite(val url: String) : NovexCommand()
    data class SearchGoogle(val query: String) : NovexCommand()
    data class OpenMapsNavigation(val destination: String) : NovexCommand()
    data class ShareText(val text: String) : NovexCommand()
    data class CopyText(val text: String) : NovexCommand()
    data class SaveMemory(val category: String, val content: String) : NovexCommand()
    data class Chat(val text: String) : NovexCommand()
}

/**
 * Pure Kotlin language detector (English & Nepali ONLY) and command parser.
 * Easy to unit-test with zero Android dependencies.
 */
object LanguageAndCommandParser {

    private val nepaliMarkers = setOf(
        "namaste", "namaskar", "kasto", "cha", "chha", "chhu", "chhau", "chan", "chhan",
        "sanchai", "tapai", "timi", "mero", "timro", "hamro", "tapaiko", "malai",
        "khol", "khola", "kholdinu", "kholdinuhos", "banda", "gara", "garnus", "garnuhos",
        "huncha", "hunchha", "hunxa", "ho", "hoina", "k", "ke", "kina", "kahile", "kaha",
        "mausam", "samaya", "aaja", "bholi", "hijo", "dhanyabad", "dhanyabaad",
        "batao", "bataunus", "bhan", "bhana", "bhannus", "yaad", "rakh", "rakha", "rakhnus",
        "naam", "nepali", "paani", "khana", "sathi", "kripaya", "hajur", "madat", "sahayog",
        "garchu", "garchhu", "garna", "chaahanchu", "chahanchu"
    )

    private val supportedApps = listOf(
        "youtube" to listOf("youtube", "you tube", "युट्युब", "यु ट्युब"),
        "facebook" to listOf("facebook", "face book", "fb", "फेसबुक"),
        "tiktok" to listOf("tiktok", "tik tok", "टिकटक", "टिक टक"),
        "instagram" to listOf("instagram", "insta", "इन्स्टाग्राम"),
        "chrome" to listOf("chrome", "google chrome", "browser", "क्रोम"),
        "maps" to listOf("google maps", "google map", "maps", "map", "म्याप्स", "नक्सा"),
        "settings" to listOf("settings", "setting", "phone settings", "सेटिङ", "सेटिङ्स"),
        "camera" to listOf("camera", "क्यामेरा"),
        "gallery" to listOf("gallery", "photos", "google photos", "ग्यालेरी", "फोटो")
    )

    fun detectLanguage(input: String, configuredMode: String = "auto"): NovexLanguage {
        if (configuredMode == "en") return NovexLanguage.ENGLISH
        if (configuredMode == "ne") return NovexLanguage.NEPALI

        val trimmed = input.trim()
        if (trimmed.isEmpty()) return NovexLanguage.ENGLISH

        // Check Devanagari Unicode block (U+0900..U+097F)
        val devanagariCount = trimmed.count { it in '\u0900'..'\u097F' }
        if (devanagariCount > 0) {
            return NovexLanguage.NEPALI
        }

        // Check Romanized Nepali vocabulary hits
        val tokens = trimmed.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }

        val markerHits = tokens.count { it in nepaliMarkers }
        if (markerHits >= 2 || (tokens.size <= 3 && markerHits >= 1 && tokens.any {
                it in setOf("namaste", "namaskar", "khola", "kholdinu", "kholdinuhos", "dhanyabad", "dhanyabaad", "sanchai", "mausam", "samaya")
            })) {
            return NovexLanguage.NEPALI
        }

        return NovexLanguage.ENGLISH
    }

    fun normalizeForCommand(raw: String): String {
        return raw.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[,.:;!?\"'`]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun parseCommand(rawInput: String): NovexCommand {
        val cleaned = rawInput.trim()
        if (cleaned.isEmpty()) return NovexCommand.Chat("")

        val normalized = normalizeForCommand(cleaned)

        // 1. Exact Code Black activation command (always highest priority)
        if (normalized == "novex activate code black" ||
            normalized == "activate code black" && normalized.startsWith("novex") ||
            normalized.contains("novex activate code black")
        ) {
            return NovexCommand.ActivateCodeBlack
        }

        // 2. Power off command
        if (normalized == "novex power off" ||
            normalized == "novex turn off" ||
            normalized == "novex shut down" ||
            normalized == "novex shutdown" ||
            normalized == "नोभेक्स पावर अफ" ||
            normalized.contains("novex power off")
        ) {
            return NovexCommand.PowerOff
        }

        // 3. Memory saving commands
        val memoryPatterns = listOf(
            Regex("^remember(?: that)? (.+)$", RegexOption.IGNORE_CASE),
            Regex("^save(?: to)? memory (.+)$", RegexOption.IGNORE_CASE),
            Regex("^my name is ([a-zA-Z0-9\\s.'-]{1,40})$", RegexOption.IGNORE_CASE),
            Regex("^mero naam ([a-zA-Z0-9\\s.'-]{1,40}) ho$", RegexOption.IGNORE_CASE),
            Regex("^मेरो नाम (.+) हो$")
        )
        for ((index, pattern) in memoryPatterns.withIndex()) {
            val match = pattern.find(cleaned)
            if (match != null) {
                val value = match.groupValues[1].trim()
                if (value.isNotEmpty()) {
                    val category = if (index >= 2) "identity" else "instruction"
                    val content = if (index >= 2) "User's name is $value" else value
                    return NovexCommand.SaveMemory(category, content)
                }
            }
        }

        // 4. Explicit open app commands (English + Nepali)
        val isOpenIntent = normalized.startsWith("open ") ||
            normalized.startsWith("launch ") ||
            normalized.startsWith("start ") ||
            normalized.startsWith("novex open ") ||
            normalized.endsWith(" khola") ||
            normalized.endsWith(" khol") ||
            normalized.endsWith(" kholdinu") ||
            normalized.endsWith(" kholdinuhos") ||
            cleaned.contains("खोल") ||
            cleaned.contains("खोल्दिनु")

        if (isOpenIntent) {
            for ((key, aliases) in supportedApps) {
                if (aliases.any { alias ->
                        normalized == "open $alias" ||
                            normalized == "launch $alias" ||
                            normalized == "start $alias" ||
                            normalized == "novex open $alias" ||
                            normalized == "$alias khola" ||
                            normalized == "$alias khol" ||
                            normalized == "$alias kholdinu" ||
                            normalized == "$alias kholdinuhos" ||
                            normalized.contains(" $alias ") ||
                            cleaned.contains(alias, ignoreCase = true)
                    }
                ) {
                    val displayName = appDisplayName(key)
                    return NovexCommand.OpenApp(key, displayName)
                }
            }

            // Open website if a domain is mentioned
            val urlCandidate = Regex("(?:open|launch|visit|go to)\\s+(?:website\\s+)?((?:https?://)?[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)+(?:/\\S*)?)", RegexOption.IGNORE_CASE)
                .find(cleaned)?.groupValues?.getOrNull(1)
            if (!urlCandidate.isNullOrBlank()) {
                val safeUrl = if (urlCandidate.startsWith("http://", true) || urlCandidate.startsWith("https://", true)) {
                    urlCandidate.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
                } else {
                    "https://$urlCandidate"
                }
                return NovexCommand.OpenWebsite(safeUrl)
            }
        }

        // 5. Google search
        val searchMatch = Regex("^(?:novex\\s+)?(?:search google for|search for|google search|google)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(cleaned)
        if (searchMatch != null) {
            val q = searchMatch.groupValues[1].trim()
            if (q.isNotEmpty()) return NovexCommand.SearchGoogle(q)
        }

        // 6. Maps navigation
        val navMatch = Regex("^(?:novex\\s+)?(?:navigate to|directions to|take me to|find on map|show on map)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(cleaned)
        if (navMatch != null) {
            val dest = navMatch.groupValues[1].trim()
            if (dest.isNotEmpty()) return NovexCommand.OpenMapsNavigation(dest)
        }

        // 7. Share text
        val shareMatch = Regex("^(?:novex\\s+)?share\\s+(.+)$", RegexOption.IGNORE_CASE).find(cleaned)
        if (shareMatch != null) {
            val text = shareMatch.groupValues[1].trim()
            if (text.isNotEmpty()) return NovexCommand.ShareText(text)
        }

        // 8. Copy text
        val copyMatch = Regex("^(?:novex\\s+)?copy\\s+(.+)$", RegexOption.IGNORE_CASE).find(cleaned)
        if (copyMatch != null) {
            val text = copyMatch.groupValues[1].trim()
            if (text.isNotEmpty()) return NovexCommand.CopyText(text)
        }

        return NovexCommand.Chat(cleaned)
    }

    fun appDisplayName(key: String): String = when (key) {
        "youtube" -> "YouTube"
        "facebook" -> "Facebook"
        "tiktok" -> "TikTok"
        "instagram" -> "Instagram"
        "chrome" -> "Chrome"
        "maps" -> "Google Maps"
        "settings" -> "Settings"
        "camera" -> "Camera"
        "gallery" -> "Gallery"
        else -> key.replaceFirstChar { it.uppercase(Locale.ROOT) }
    }
}

/**
 * Pure state machine enforcing Code Black deactivation:
 * strictly 4 taps inside the top-right zone within 3000ms.
 * Any gap or total elapsed window exceeding 3000ms resets the sequence.
 */
class CodeBlackTapGuard(
    private val requiredTaps: Int = 4,
    private val windowMs: Long = 3_000L
) {
    private val tapTimestamps = ArrayDeque<Long>()

    data class TapResult(
        val tapCount: Int,
        val requiredTaps: Int,
        val deactivated: Boolean,
        val remainingMs: Long
    )

    @Synchronized
    fun registerCornerTap(nowMs: Long = System.currentTimeMillis()): TapResult {
        // Prune taps older than windowMs
        while (tapTimestamps.isNotEmpty() && nowMs - tapTimestamps.first() > windowMs) {
            tapTimestamps.removeFirst()
        }
        tapTimestamps.addLast(nowMs)
        val count = tapTimestamps.size
        return if (count >= requiredTaps) {
            tapTimestamps.clear()
            TapResult(
                tapCount = requiredTaps,
                requiredTaps = requiredTaps,
                deactivated = true,
                remainingMs = 0L
            )
        } else {
            val elapsed = nowMs - tapTimestamps.first()
            TapResult(
                tapCount = count,
                requiredTaps = requiredTaps,
                deactivated = false,
                remainingMs = (windowMs - elapsed).coerceAtLeast(0L)
            )
        }
    }

    @Synchronized
    fun reset() {
        tapTimestamps.clear()
    }
}
