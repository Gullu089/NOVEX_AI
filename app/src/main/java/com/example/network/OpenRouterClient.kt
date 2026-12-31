package com.example.network

import com.example.data.ConversationMessageEntity
import com.example.data.MemoryEntity
import com.example.util.NovexLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

data class OpenRouterResult(
    val success: Boolean,
    val reply: String,
    val modelUsed: String = "",
    val errorCode: String? = null
)

/**
 * Connects directly to OpenRouter (or any user-configured HTTPS OpenAI-compatible endpoint).
 * Zero hardcoded API keys — requires user-supplied key stored securely via Android Keystore.
 */
class OpenRouterClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    fun isEndpointValid(endpoint: String): Boolean {
        val uri = runCatching { URI(endpoint.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host ?: return false
        return scheme == "https" && host.isNotBlank()
    }

    suspend fun chat(
        endpoint: String,
        apiKey: String,
        model: String,
        userPrompt: String,
        replyLanguage: NovexLanguage,
        userName: String,
        memories: List<MemoryEntity>,
        recentHistory: List<ConversationMessageEntity>
    ): OpenRouterResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext OpenRouterResult(
                success = false,
                errorCode = "missing_api_key",
                reply = if (replyLanguage == NovexLanguage.NEPALI) {
                    "ओपनराउटर एपीआई की सेट गरिएको छैन। कृपया सेटिङ्स > एआई ब्रेनमा गएर आफ्नो की राख्नुहोस्।"
                } else {
                    "OpenRouter API key is not configured yet. Open Settings, select AI Brain, and enter your API key to activate full neural reasoning."
                }
            )
        }

        if (!isEndpointValid(endpoint)) {
            return@withContext OpenRouterResult(
                success = false,
                errorCode = "invalid_endpoint",
                reply = if (replyLanguage == NovexLanguage.NEPALI) {
                    "अमान्य HTTPS एन्डपोइन्ट यूआरएल। कृपया सेटिङ्स जाँच गर्नुहोस्।"
                } else {
                    "The configured API endpoint must be a valid HTTPS URL. Please check AI Brain settings."
                }
            )
        }

        val messagesArray = JSONArray()
        messagesArray.put(
            JSONObject()
                .put("role", "system")
                .put("content", buildSystemPrompt(replyLanguage, userName, memories))
        )

        // Attach recent conversation context (avoid duplicating current prompt)
        val filteredHistory = recentHistory.takeLast(12)
        for (msg in filteredHistory) {
            val role = when (msg.role) {
                "assistant" -> "assistant"
                "user" -> "user"
                else -> continue
            }
            messagesArray.put(
                JSONObject()
                    .put("role", role)
                    .put("content", msg.content)
            )
        }

        if (filteredHistory.lastOrNull()?.let { it.role == "user" && it.content == userPrompt } != true) {
            messagesArray.put(
                JSONObject()
                    .put("role", "user")
                    .put("content", userPrompt)
            )
        }

        val payload = JSONObject()
            .put("model", model.trim())
            .put("messages", messagesArray)
            .put("temperature", 0.7)
            .put("max_tokens", 900)

        val request = Request.Builder()
            .url(endpoint.trim())
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .header("Content-Type", "application/json")
            .header("HTTP-Referer", "https://novex.assistant.local")
            .header("X-Title", "NOVEX Personal AI Assistant")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val serverMsg = runCatching {
                        JSONObject(rawBody).optJSONObject("error")?.optString("message")
                    }.getOrNull().orEmpty()
                    val code = response.code
                    return@withContext OpenRouterResult(
                        success = false,
                        errorCode = "http_$code",
                        reply = if (replyLanguage == NovexLanguage.NEPALI) {
                            "एआई जडान त्रुटि ($code)। ${serverMsg.ifBlank { "कृपया एपीआई की र मोडेल जाँच गर्नुहोस्।" }}"
                        } else {
                            "AI service returned error $code. ${serverMsg.ifBlank { "Check your OpenRouter key, credits, or model name." }}"
                        }
                    )
                }

                val json = JSONObject(rawBody)
                val choices = json.optJSONArray("choices")
                val content = choices?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    .orEmpty()

                if (content.isEmpty()) {
                    OpenRouterResult(
                        success = false,
                        errorCode = "empty_response",
                        reply = if (replyLanguage == NovexLanguage.NEPALI) {
                            "मोडेलबाट खाली जवाफ आयो। कृपया फेरि प्रयास गर्नुहोस्।"
                        } else {
                            "The model returned an empty response. Please try again."
                        }
                    )
                } else {
                    OpenRouterResult(
                        success = true,
                        reply = content,
                        modelUsed = json.optString("model", model)
                    )
                }
            }
        }.getOrElse { ex ->
            OpenRouterResult(
                success = false,
                errorCode = "network_error",
                reply = if (replyLanguage == NovexLanguage.NEPALI) {
                    "नेटवर्क जडान असफल भयो। कृपया इन्टरनेट जाँच गर्नुहोस्।"
                } else {
                    "Network error while contacting OpenRouter: ${ex.message ?: "connection failed"}."
                }
            )
        }
    }

    private fun buildSystemPrompt(
        replyLanguage: NovexLanguage,
        userName: String,
        memories: List<MemoryEntity>
    ): String {
        val sb = StringBuilder()
        sb.appendLine("You are NOVEX, an advanced, calm, sharp, JARVIS-inspired personal AI assistant on Android.")
        sb.appendLine("Capabilities: natural conversation, coding & programming help, image prompt writing, trading analysis (always note risk disclaimers, not financial advice), study assistance, and general knowledge.")
        sb.appendLine("Keep spoken responses concise, clear, and conversational unless the user asks for detailed code or long analysis.")
        if (replyLanguage == NovexLanguage.NEPALI) {
            sb.appendLine("CRITICAL LANGUAGE RULE: Respond strictly in natural conversational Nepali (Devanagari script). Do NOT reply in English except for code snippets or technical terms.")
        } else {
            sb.appendLine("CRITICAL LANGUAGE RULE: Respond strictly in natural conversational English.")
        }
        if (userName.isNotBlank()) {
            sb.appendLine("The user's name is $userName.")
        }
        if (memories.isNotEmpty()) {
            sb.appendLine("Persistent user memories to respect:")
            memories.take(15).forEach { mem ->
                sb.appendLine("- [${mem.category}] ${mem.content}")
            }
        }
        return sb.toString()
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val RECOMMENDED_MODELS = listOf(
            "openai/gpt-4o-mini" to "GPT-4o Mini (Fast)",
            "openai/gpt-4o" to "GPT-4o (Flagship)",
            "anthropic/claude-3.5-sonnet" to "Claude 3.5 Sonnet",
            "google/gemini-2.0-flash-001" to "Gemini 2.0 Flash",
            "meta-llama/llama-3.3-70b-instruct" to "Llama 3.3 70B",
            "deepseek/deepseek-chat" to "DeepSeek V3"
        )
    }
}
