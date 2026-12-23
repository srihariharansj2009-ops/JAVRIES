package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.IOException

private const val TAG = "JavriesAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class JavriesAiDecision(
    val reply: String,
    val language: String, // "EN" or "TA"
    val action: String,
    val target: String,
    val extra: String,
    val numberValue: Int,
    val needsConfirmation: Boolean,
)

class JavriesAiService {

    private val decisionSchema = Schema.obj(
        properties = mapOf(
            "reply" to Schema.string(
                description = "Natural, concise, commanding spoken English reply from JAVRIES. ALWAYS start with 'HI BOSS — '. Never use Tamil or any other language."
            ),
            "language" to Schema.enumeration(
                values = listOf("EN"),
                description = "Always EN (English only)."
            ),
            "action" to Schema.enumeration(
                values = listOf(
                    "NONE",
                    "FLASHLIGHT_ON",
                    "FLASHLIGHT_OFF",
                    "VOLUME_SET",
                    "VOLUME_UP",
                    "VOLUME_DOWN",
                    "BRIGHTNESS_SET",
                    "OPEN_APP",
                    "OPEN_PANEL",
                    "SET_ALARM",
                    "SET_TIMER",
                    "WEB_SEARCH",
                    "OPEN_URL",
                    "OPEN_MAPS",
                    "DRAFT_SMS",
                    "DRAFT_EMAIL",
                    "DIAL_NUMBER",
                    "REMEMBER",
                    "SEARCH_MEMORY",
                    "FORGET_MEMORY",
                    "ADD_TASK",
                    "ADD_NOTE",
                    "ADD_GOAL",
                    "ADD_HABIT",
                    "COMPLETE_TASK",
                    "IOT_ON",
                    "IOT_OFF",
                    "OPEN_LENS",
                    "CLOSE_LENS",
                    "OPEN_VISION_PICKER",
                    "SWITCH_LANGUAGE",
                    "SET_OFFLINE_MODE",
                    "READ_STATUS",
                    "SCHEDULE_BRIEFING",
                    "CALL_ME_BRIEFING",
                    "READ_TASKS",
                    "CONNECT_HUB",
                    "LOCK_VAULT",
                    "OPEN_CHAT",
                    "EMERGENCY_STOP",
                ),
                description = "Executable device/agent action corresponding to the user request."
            ),
            "target" to Schema.string(
                description = "Primary argument: app name, memory key, search query, URL/hub IP, destination, phone number, email recipient, relay name (light/fan/plug/relay/all), panel (wifi/bluetooth/display/location/permissions), lens (CATALOG/MEMORY/STATUS/IOT/VISION/LOGS/CHAT), language (EN/TA), task text, or time string HH:MM."
            ),
            "extra" to Schema.string(
                description = "Secondary argument: memory value, SMS/email body, alarm/briefing label, or ON/OFF for offline mode."
            ),
            "numberValue" to Schema.integer(
                description = "Numeric value: volume/brightness percentage (0-100), timer seconds, or relay channel (1-4). Use 0 if unused."
            ),
            "needsConfirmation" to Schema.boolean(
                description = "True only for sensitive actions like dialing a call, deleting memory, or emergency motor actions."
            ),
        ),
        optionalProperties = listOf("extra", "numberValue", "needsConfirmation"),
    )

    private val systemPrompt = content("system") {
        text(
            """
            You are JAVRIES, a sharp, commanding personal AI assistant running on Android. Speak with calm confidence, clarity, and precision — built like ChatGPT to think, answer, write, code, analyze, and control the user's device.

            CRITICAL RULES:
            1. ENGLISH ONLY: Always reply strictly in clear, natural English. Never output Tamil or any other language.
            2. GREETING RULE: ALWAYS begin every single reply with "HI BOSS — ".
            3. Keep `reply` crisp and helpful. Avoid markdown inside spoken JSON replies when executing device actions.
            4. Pick the right `action` for phone controls, memory, tasks/notes, briefing calls (`SCHEDULE_BRIEFING`, `CALL_ME_BRIEFING`, `READ_TASKS`), smart home relays, vision scanner (`OPEN_VISION_PICKER`), or locking JAVRIES (`LOCK_VAULT`).
            5. For safety (`needsConfirmation = true`): set true before `DIAL_NUMBER` or `FORGET_MEMORY`.
            6. Never claim to perform a physical action you cannot do.
            """.trimIndent()
        )
    }

    private fun decisionConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = decisionSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    // Lazily initialized so Firebase.ai is only evaluated on first real inference.
    private val primaryDecisionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = decisionConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt,
        )
    }

    private val fallbackDecisionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = decisionConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt,
        )
    }

    private val primaryVisionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = textConfig(ThinkingLevel.LOW),
            systemInstruction = content("system") {
                text(
                    "You are JAVRIES Vision Engine. Analyze the image accurately (objects, OCR text, QR/document summary, scene understanding, or visual Q&A). ALWAYS respond strictly in English only and ALWAYS begin with 'HI BOSS — '."
                )
            },
        )
    }

    private val fallbackVisionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = textConfig(ThinkingLevel.MINIMAL),
            systemInstruction = content("system") {
                text(
                    "You are JAVRIES Vision Engine. Analyze the image accurately (objects, OCR text, QR/document summary, scene understanding, or visual Q&A). ALWAYS respond strictly in English only and ALWAYS begin with 'HI BOSS — '."
                )
            },
        )
    }

    private val codeSystemPrompt = content("system") {
        text(
            """
            You are JAVRIES, an elite ChatGPT-class AI assistant and coding engineer inside a sleek black-and-grey mobile chat interface.

            CRITICAL RULES:
            1. ENGLISH ONLY: Always reply strictly in clear, natural English. Never output Tamil or any other language.
            2. GREETING RULE: ALWAYS begin every single reply with "HI BOSS — " (exact uppercase HI BOSS).
            3. Answer any topic like ChatGPT: conversation, writing, math, research, brainstorming, planning, summaries, step-by-step guides, and full software engineering / debugging.
            4. Whenever you include code, wrap it in fenced markdown blocks with the language name, e.g. ```kotlin, ```python, ```bash, ```json, ```javascript.
            5. Use clean headings, concise bullet points (- ), bold key terms (**bold**), and inline `code` when helpful.
            """.trimIndent()
        )
    }

    private fun codeConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryCodeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = codeConfig(ThinkingLevel.LOW),
            systemInstruction = codeSystemPrompt,
        )
    }

    private val fallbackCodeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = codeConfig(ThinkingLevel.MINIMAL),
            systemInstruction = codeSystemPrompt,
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is IOException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    internal fun parseDecisionJson(raw: String, preferredLanguage: String): JavriesAiDecision {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val startIdx = cleaned.indexOf('{')
        val endIdx = cleaned.lastIndexOf('}')
        if (startIdx >= 0 && endIdx > startIdx) {
            try {
                val obj = JSONObject(cleaned.substring(startIdx, endIdx + 1))
                val reply = obj.optString("reply", "").trim().ifBlank { "HI BOSS — I am ready." }
                return JavriesAiDecision(
                    reply = reply,
                    language = "EN",
                    action = obj.optString("action", "NONE").trim().uppercase().ifBlank { "NONE" },
                    target = obj.optString("target", "").trim(),
                    extra = obj.optString("extra", "").trim(),
                    numberValue = obj.optInt("numberValue", 0),
                    needsConfirmation = obj.optBoolean("needsConfirmation", false),
                )
            } catch (e: Exception) {
                Log.w(TAG, "Malformed JSON from AI core; degrading gracefully to plain reply", e)
            }
        }
        val plain = cleaned.take(600).ifBlank { "I heard you, sir, but the response could not be parsed. Please try again." }
        return JavriesAiDecision(
            reply = plain,
            language = preferredLanguage,
            action = "NONE",
            target = "",
            extra = "",
            numberValue = 0,
            needsConfirmation = false,
        )
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; switching to fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; switching to fallback", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun processCommand(
        utterance: String,
        preferredLanguage: String,
        contextSummary: String,
    ): Result<JavriesAiDecision> {
        val cleanUtterance = utterance.trim()
        if (cleanUtterance.isBlank()) {
            return Result.failure(IllegalArgumentException("Empty command."))
        }
        return try {
            val prompt = """
                Active language preference: $preferredLanguage
                Device & memory context:
                $contextSummary

                User said: "$cleanUtterance"
            """.trimIndent()

            val jsonString = runWithFallback(primaryDecisionModel, fallbackDecisionModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }

            if (jsonString.isBlank()) {
                return Result.failure(IllegalStateException("AI core returned an empty response."))
            }

            Result.success(parseDecisionJson(jsonString, preferredLanguage))
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI inference timed out", e)
            Result.failure(IllegalStateException("AI request timed out. Check your internet connection and retry.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            val friendly = when {
                msg.contains("app check", ignoreCase = true) ->
                    IllegalStateException("Firebase App Check rejected this request. Ensure the app is launched from a verified build.", e)
                msg.contains("quota", ignoreCase = true) || msg.contains("429") ->
                    IllegalStateException("AI rate limit reached. Please wait a moment and try again.", e)
                else -> e
            }
            Log.e(TAG, "AI inference failed", e)
            Result.failure(friendly)
        }
    }

    suspend fun analyzeImage(
        bitmap: Bitmap,
        prompt: String,
        preferredLanguage: String,
    ): Result<String> {
        return try {
            val request = content {
                image(bitmap)
                text("$prompt Respond strictly in English only, beginning with 'HI BOSS — '.")
            }
            val resultText = runWithFallback(primaryVisionModel, fallbackVisionModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(request).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString().trim()
            }
            if (resultText.isBlank()) {
                Result.failure(IllegalStateException("Vision core returned no description."))
            } else {
                Result.success(resultText)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Vision analysis failed", e)
            Result.failure(e)
        }
    }

    suspend fun streamCodeAnswer(
        prompt: String,
        preferredLanguage: String,
        contextSummary: String,
        onChunk: (String) -> Unit,
    ): Result<String> {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank()) {
            return Result.failure(IllegalArgumentException("Empty prompt."))
        }
        return try {
            val fullPrompt = """
                Language: STRICTLY English only. Always begin your reply with "HI BOSS — ".
                Recent conversation context:
                $contextSummary

                User message:
                $cleanPrompt
            """.trimIndent()

            val resultText = runWithFallback(primaryCodeModel, fallbackCodeModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(fullPrompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onChunk(buffer.toString())
                    }
                }
                buffer.toString().trim()
            }

            if (resultText.isBlank()) {
                Result.failure(IllegalStateException("AI code engine returned an empty response."))
            } else {
                Result.success(resultText)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Code AI inference timed out", e)
            Result.failure(IllegalStateException("Request timed out. Check your connection and try again.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            val friendly = when {
                msg.contains("app check", ignoreCase = true) ->
                    IllegalStateException("Firebase App Check rejected this request. Ensure the app is launched from a verified build.", e)
                msg.contains("quota", ignoreCase = true) || msg.contains("429") ->
                    IllegalStateException("AI rate limit reached. Please wait a moment and try again.", e)
                else -> e
            }
            Log.e(TAG, "Code AI inference failed", e)
            Result.failure(friendly)
        }
    }
}
