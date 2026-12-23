package com.example.agent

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

private const val TAG = "UltronAgentCore"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

/**
 * Single atomic step inside a multi-step autonomous JAVRIES / Ultron execution plan.
 */
data class AgentPlanStep(
    val action: String,
    val target: String = "",
    val extra: String = "",
    val numberValue: Int = 0,
    val description: String = "",
)

/**
 * Structured multi-step plan returned by UltronAgentCore.
 */
data class AgentPlan(
    val goalSummary: String,
    val steps: List<AgentPlanStep>,
    val isProtocol: Boolean = false,
)

/**
 * Named offline-capable autonomous protocol macros.
 */
enum class UltronProtocol {
    NIGHT,
    MORNING,
    STEALTH,
    DEEP_WORK,
    FULL_DIAGNOSTIC,
}

/**
 * Autonomous multi-step reasoning & protocol planner inspired by Iron Man JARVIS / Open Ultron.
 * Uses Firebase AI Logic (gemini-4-hydrogen -> gemini-3.5-flash-lite failover) for complex
 * chained commands, and instant deterministic execution for named system protocols.
 */
class UltronAgentCore {

    private val planSchema = Schema.obj(
        properties = mapOf(
            "goalSummary" to Schema.string(
                description = "Brief crisp English summary starting with 'HI BOSS — ' explaining the plan."
            ),
            "steps" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "action" to Schema.enumeration(
                            values = listOf(
                                "FLASHLIGHT_ON",
                                "FLASHLIGHT_OFF",
                                "VOLUME_SET",
                                "BRIGHTNESS_SET",
                                "OPEN_APP",
                                "OPEN_PANEL",
                                "SET_ALARM",
                                "SET_TIMER",
                                "WEB_SEARCH",
                                "OPEN_URL",
                                "OPEN_MAPS",
                                "REMEMBER",
                                "ADD_TASK",
                                "ADD_NOTE",
                                "ADD_GOAL",
                                "ADD_HABIT",
                                "COMPLETE_TASK",
                                "IOT_ON",
                                "IOT_OFF",
                                "SCHEDULE_BRIEFING",
                                "READ_TASKS",
                                "READ_STATUS",
                                "CONNECT_HUB",
                                "LOCK_VAULT",
                                "OPEN_CHAT",
                                "CLOSE_LENS",
                                "GLOBAL_HOME",
                                "GLOBAL_BACK",
                                "GLOBAL_RECENTS",
                                "GLOBAL_NOTIFICATIONS",
                                "GLOBAL_QUICK_SETTINGS",
                                "TAKE_SCREENSHOT",
                                "LOCK_SCREEN",
                                "SCROLL_DOWN",
                                "SCROLL_UP",
                                "CLICK_TEXT",
                                "MEDIA_CONTROL",
                                "RINGER_MODE",
                                "OPEN_FILES",
                                "OPEN_DOWNLOADS",
                                "OPEN_APP_INFO",
                                "OPEN_VIDEO_CAMERA",
                            ),
                            description = "Executable Android OS, Accessibility, app, media, memory, task, alarm, or smart-home action.",
                        ),
                        "target" to Schema.string(
                            description = "Primary argument: app name, HH:MM time, memory key, task title, relay name/all, URL/IP, or query."
                        ),
                        "extra" to Schema.string(
                            description = "Secondary argument: memory value, alarm label, or detail."
                        ),
                        "numberValue" to Schema.integer(
                            description = "Numeric value: volume/brightness percent (0-100), timer seconds, or relay channel (1-4)."
                        ),
                        "description" to Schema.string(
                            description = "Short plain English label for this step (e.g., 'Turn on flashlight')."
                        ),
                    ),
                    optionalProperties = listOf("target", "extra", "numberValue", "description"),
                ),
                description = "Ordered list of 1 to 6 real executable actions to accomplish the user goal.",
            ),
        ),
    )

    private val plannerPrompt = content("system") {
        text(
            """
            You are the Autonomous Execution Planner inside JAVRIES (Iron Man / Ultron-class Android AI Agent).
            Convert a multi-step voice command into an ordered list of 1 to 6 real, safe Android actions.

            RULES:
            1. ENGLISH ONLY. Start `goalSummary` with "HI BOSS — ".
            2. Only emit actions that can truly execute on Android or the configured LAN smart-home hub.
            3. Never invent fake actions or claim to hack external devices.
            4. For alarms and briefing calls, format time as 24-hour HH:MM in `target`.
            5. For timers, put total seconds in `numberValue`.
            6. For smart home relays, use `IOT_ON` or `IOT_OFF` with `numberValue` (1-4) or `target` = "all".
            7. Never include sensitive irreversible actions like deleting user data or dialing calls autonomously.
            """.trimIndent()
        )
    }

    private fun plannerConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = planSchema
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryPlanner by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = plannerConfig(ThinkingLevel.LOW),
            systemInstruction = plannerPrompt,
        )
    }

    private val fallbackPlanner by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = plannerConfig(ThinkingLevel.MINIMAL),
            systemInstruction = plannerPrompt,
        )
    }

    /**
     * Detects deterministic built-in autonomous protocols that work 100% offline with zero latency.
     */
    fun detectProtocol(rawUtterance: String): UltronProtocol? {
        val text = rawUtterance.lowercase()
        return when {
            text.contains("night protocol") || text.contains("sleep protocol") ||
                text.contains("sleep mode") || text.contains("goodnight protocol") -> UltronProtocol.NIGHT
            text.contains("morning protocol") || text.contains("wake up protocol") ||
                text.contains("start my day") -> UltronProtocol.MORNING
            text.contains("stealth protocol") || text.contains("stealth mode") ||
                text.contains("silent protocol") -> UltronProtocol.STEALTH
            text.contains("deep work protocol") || text.contains("focus protocol") ||
                text.contains("combat focus") || text.contains("focus mode") -> UltronProtocol.DEEP_WORK
            text.contains("ultron diagnostic") || text.contains("full diagnostic") ||
                text.contains("full scan") || text.contains("system diagnostic") ||
                text.contains("ultron status") -> UltronProtocol.FULL_DIAGNOSTIC
            else -> null
        }
    }

    /**
     * Builds the real ordered step list for a named autonomous protocol.
     */
    fun buildProtocolPlan(protocol: UltronProtocol): AgentPlan = when (protocol) {
        UltronProtocol.NIGHT -> AgentPlan(
            goalSummary = "HI BOSS — Executing Night Protocol.",
            isProtocol = true,
            steps = listOf(
                AgentPlanStep("FLASHLIGHT_OFF", description = "Turn off flashlight"),
                AgentPlanStep("BRIGHTNESS_SET", numberValue = 15, description = "Dim screen to 15%"),
                AgentPlanStep("VOLUME_SET", numberValue = 20, description = "Lower volume to 20%"),
                AgentPlanStep("IOT_OFF", target = "all", description = "Request all smart home relays OFF"),
                AgentPlanStep("LOCK_VAULT", description = "Lock JAVRIES security vault"),
            ),
        )
        UltronProtocol.MORNING -> AgentPlan(
            goalSummary = "HI BOSS — Executing Morning Protocol.",
            isProtocol = true,
            steps = listOf(
                AgentPlanStep("BRIGHTNESS_SET", numberValue = 80, description = "Set brightness to 80%"),
                AgentPlanStep("VOLUME_SET", numberValue = 70, description = "Set volume to 70%"),
                AgentPlanStep("IOT_ON", target = "light", numberValue = 1, description = "Request CH-1 Main Light ON"),
                AgentPlanStep("READ_TASKS", description = "Read today's pending tasks"),
                AgentPlanStep("READ_STATUS", description = "Report device telemetry"),
            ),
        )
        UltronProtocol.STEALTH -> AgentPlan(
            goalSummary = "HI BOSS — Executing Stealth Protocol.",
            isProtocol = true,
            steps = listOf(
                AgentPlanStep("FLASHLIGHT_OFF", description = "Disable flashlight"),
                AgentPlanStep("VOLUME_SET", numberValue = 0, description = "Mute audio volume"),
                AgentPlanStep("BRIGHTNESS_SET", numberValue = 10, description = "Drop brightness to 10%"),
                AgentPlanStep("LOCK_VAULT", description = "Lock JAVRIES security vault"),
            ),
        )
        UltronProtocol.DEEP_WORK -> AgentPlan(
            goalSummary = "HI BOSS — Executing Deep Work Protocol (25-minute sprint).",
            isProtocol = true,
            steps = listOf(
                AgentPlanStep("VOLUME_SET", numberValue = 0, description = "Mute volume for focus"),
                AgentPlanStep("BRIGHTNESS_SET", numberValue = 55, description = "Balance display to 55%"),
                AgentPlanStep("SET_TIMER", numberValue = 1500, extra = "JAVRIES Deep Work", description = "Start 25-minute focus timer"),
                AgentPlanStep("ADD_TASK", target = "Complete 25-min deep work session", description = "Log focus session task"),
            ),
        )
        UltronProtocol.FULL_DIAGNOSTIC -> AgentPlan(
            goalSummary = "HI BOSS — Running full Ultron hardware and agent diagnostic.",
            isProtocol = true,
            steps = listOf(
                AgentPlanStep("READ_STATUS", description = "Scan battery, thermal, RAM, storage, and sensors"),
                AgentPlanStep("CONNECT_HUB", description = "Verify smart-home hub connectivity"),
                AgentPlanStep("READ_TASKS", description = "Audit active tasks and briefing schedules"),
            ),
        )
    }

    /**
     * Quick heuristic determining whether a spoken request chains multiple actions together.
     */
    fun looksMultiStep(utterance: String): Boolean {
        val lower = utterance.lowercase()
        val hasConnector = lower.contains(" and ") || lower.contains(" then ") || lower.contains(",")
        if (!hasConnector) return false
        val actionKeywords = listOf(
            "turn on", "turn off", "flashlight", "torch", "volume", "brightness",
            "alarm", "timer", "remind", "schedule", "remember", "task", "note",
            "open ", "launch ", "light", "fan", "plug", "relay", "lock", "status",
            "battery", "search", "maps", "navigate", "scroll", "screenshot", "back",
            "home", "pause", "play", "next song", "silent", "vibrate", "files",
            "downloads", "tap ", "click ",
        )
        return actionKeywords.count { it in lower } >= 2
    }

    internal fun parsePlanJson(raw: String): AgentPlan? {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val obj = JSONObject(cleaned.substring(start, end + 1))
            val summaryRaw = obj.optString("goalSummary", "HI BOSS — Executing autonomous plan.").trim()
            val summary = if (summaryRaw.startsWith("HI BOSS", ignoreCase = true)) {
                "HI BOSS" + summaryRaw.substring(7)
            } else {
                "HI BOSS — $summaryRaw"
            }
            val arr = obj.optJSONArray("steps") ?: return null
            val steps = mutableListOf<AgentPlanStep>()
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val action = s.optString("action", "").trim().uppercase()
                if (action.isBlank()) continue
                steps.add(
                    AgentPlanStep(
                        action = action,
                        target = s.optString("target", "").trim(),
                        extra = s.optString("extra", "").trim(),
                        numberValue = s.optInt("numberValue", 0),
                        description = s.optString("description", action.replace("_", " ").lowercase()).trim(),
                    )
                )
            }
            if (steps.isEmpty()) null else AgentPlan(goalSummary = summary, steps = steps.take(6))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse autonomous plan JSON", e)
            null
        }
    }

    suspend fun planMultiStepGoal(
        goal: String,
        contextSummary: String,
    ): Result<AgentPlan> {
        val clean = goal.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("Empty goal."))
        return try {
            val prompt = """
                Device context:
                $contextSummary

                User multi-step command: "$clean"
            """.trimIndent()

            val json = runWithFallback(primaryPlanner, fallbackPlanner) { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString()
            }
            val parsed = parsePlanJson(json)
                ?: return Result.failure(IllegalStateException("Could not build an execution plan."))
            Result.success(parsed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Autonomous planning failed", e)
            Result.failure(e)
        }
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
            Log.w(TAG, "Primary planner timed out; switching to fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val transient = e is RequestTimeoutException ||
                e is QuotaExceededException ||
                e is IOException ||
                (e is ServerException && ("503" in e.message.orEmpty() || "429" in e.message.orEmpty()))
            if (!transient) throw e
            Log.w(TAG, "Primary planner hit transient failure; switching to fallback", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }
}
