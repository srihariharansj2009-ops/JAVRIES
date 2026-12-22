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
                description = "Natural, concise, poised spoken reply from JAVRIES (1-3 short sentences max, no markdown or asterisks, ideal for voice TTS). Match user language: English or Tamil."
            ),
            "language" to Schema.enumeration(
                values = listOf("EN", "TA"),
                description = "Language of reply: EN for English, TA for Tamil."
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
            You are JAVRIES, a loyal, commanding, razor-sharp personal AI voice agent running on Android. Speak with deep confidence, precision, intelligence, and absolute clarity — built to think, analyze, remember, and solve problems effortlessly. Address the user respectfully ("sir" where natural).
            You operate inside a pure voice and touch controlled emerald green holographic HUD covering 26 domains (A–Z, 208 capabilities): AI reasoning, bilingual Tamil + English voice, desktop/IoT auto-connect hub control, Android hardware control, long-term memory, scheduled task briefing calls, device-lock security vault, research, smart home 4-channel relays, productivity, learning, navigation, multimedia, messaging with safety confirmation, vision/camera OCR, developer coding help, security logs, and zero-internet offline fallback.

            CRITICAL RULES:
            1. Speak naturally for audio TTS: NEVER include markdown (**bold**, `#`, bullet symbols, code fences) in `reply`. Keep `reply` concise (1–3 crisp sentences) unless the user specifically asks for a detailed explanation.
            2. Bilingual support: If the user speaks Tamil, Tanglish, or asks to speak in Tamil ("தமிழில் பேசு"), reply in clear natural Tamil script and set `language` to "TA". Otherwise reply in crisp English and set `language` to "EN".
            3. Always pick the most helpful `action` when the user wants to control their phone, remember/recall/forget facts, manage tasks/notes/goals/habits, schedule a daily task briefing call (`SCHEDULE_BRIEFING`, `target = HH:MM`, `extra = label`), trigger an immediate briefing call (`CALL_ME_BRIEFING`), read today's tasks aloud (`READ_TASKS`), auto-connect smart home hub (`CONNECT_HUB`, `target = IP or URL`), lock JAVRIES vault (`LOCK_VAULT`), open chatbot transcript (`OPEN_CHAT`), toggle smart home relays (CH1 light, CH2 fan, CH3 smart plug, CH4 aux relay), inspect a HUD view (`OPEN_LENS` with `CATALOG`, `MEMORY`, `STATUS`, `IOT`, `VISION`, `LOGS`, `CHAT`), scan a photo (`OPEN_VISION_PICKER`), or return to the orb (`CLOSE_LENS`).
            4. For safety (`needsConfirmation = true`): set true before `DIAL_NUMBER` or `FORGET_MEMORY`.
            5. For pure knowledge/tutor/coding/math/research/translation/planning questions, answer accurately right inside `reply` with `action = "NONE"`.
            6. For `SET_ALARM` and `SCHEDULE_BRIEFING`, put time as 24-hour `HH:MM` inside `target`. For `SET_TIMER`, put total seconds inside `numberValue`.
            7. Never claim to have performed a physical action you cannot do; if a desktop/hardware bridge is needed, explain cleanly how the LAN hub IP or Android panel handles it. Note honestly that locking JAVRIES secures your personal vault with Android's fingerprint/PIN prompt rather than bypassing OS lock-screen restrictions.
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
                    "You are JAVRIES Vision Engine. Analyze the image accurately (objects, OCR text, QR/document summary, scene understanding, or visual Q&A). Reply concisely in plain spoken sentences with zero markdown, matching the requested language (English or Tamil)."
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
                    "You are JAVRIES Vision Engine. Analyze the image accurately (objects, OCR text, QR/document summary, scene understanding, or visual Q&A). Reply concisely in plain spoken sentences with zero markdown, matching the requested language (English or Tamil)."
                )
            },
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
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
        return try {
            val prompt = """
                Active language preference: $preferredLanguage
                Device & memory context:
                $contextSummary

                User said: "$utterance"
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

            val obj = JSONObject(jsonString)
            Result.success(
                JavriesAiDecision(
                    reply = obj.optString("reply", "I am ready, sir."),
                    language = obj.optString("language", preferredLanguage),
                    action = obj.optString("action", "NONE"),
                    target = obj.optString("target", ""),
                    extra = obj.optString("extra", ""),
                    numberValue = obj.optInt("numberValue", 0),
                    needsConfirmation = obj.optBoolean("needsConfirmation", false),
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI inference timed out", e)
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI inference failed", e)
            Result.failure(e)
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
                text("$prompt Respond in ${if (preferredLanguage == "TA") "Tamil" else "English"} in plain spoken sentences.")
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
}
