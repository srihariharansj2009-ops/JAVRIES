package com.example

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.agent.PredictiveEngine
import com.example.agent.ScienceEngine
import com.example.agent.UltronAgentCore
import com.example.agent.UltronProtocol
import com.example.agent.UltronWatchdog
import com.example.control.JavriesAccessibilityService
import com.example.data.ai.JavriesAiService
import com.example.data.catalog.FeatureCatalog
import com.example.data.catalog.IronManCapabilities
import com.example.data.local.JavriesDatabase
import com.example.data.local.TaskEntry
import com.example.device.DeviceController
import com.example.device.DeviceTelemetry
import com.example.device.RelayOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JavriesRepairTests {

    @Test
    fun hubUrlNormalizationAcceptsHttpHttpsAndRejectsUnsafeSchemes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = DeviceController(context)

        assertEquals("http://192.168.1.50", controller.normalizeHubUrl("192.168.1.50/"))
        assertEquals("https://hub.local:8443", controller.normalizeHubUrl("https://hub.local:8443/"))
        assertEquals("", controller.normalizeHubUrl("javascript://alert(1)"))
        assertEquals("", controller.normalizeHubUrl("file:///etc/passwd"))
        assertEquals("", controller.normalizeHubUrl("   "))
        assertEquals("http://192.168.1.50/relay/2", controller.relayUrlForChannel("192.168.1.50", 2))
    }

    @Test
    fun triggerIotRelayWithoutHubReportsLocalOnlyNotHardwareConfirmed() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = DeviceController(context)
        val result = controller.triggerIotRelay("", true)
        assertEquals(RelayOutcome.LOCAL_ONLY_NO_HUB, result.outcome)
        assertTrue(result.message.contains("NOT switched"))
    }

    @Test
    fun aiDecisionParserHandlesFencedAndMalformedJsonGracefully() {
        val service = JavriesAiService()

        val fenced = """
            ```json
            {"reply":"Light on, sir.","language":"ta","action":"iot_on","target":"light","extra":"","numberValue":1,"needsConfirmation":false}
            ```
        """.trimIndent()
        val parsed = service.parseDecisionJson(fenced, "EN")
        assertEquals("Light on, sir.", parsed.reply)
        assertEquals("EN", parsed.language)
        assertEquals("IOT_ON", parsed.action)
        assertEquals("light", parsed.target)
        assertEquals(1, parsed.numberValue)

        val broken = "Here is a plain reply without json"
        val fallback = service.parseDecisionJson(broken, "EN")
        assertEquals("NONE", fallback.action)
        assertEquals(broken, fallback.reply)
    }

    @Test
    fun featureCatalogContainsExactly26CategoriesAnd208UniqueFeatures() {
        assertEquals(26, FeatureCatalog.categories.size)
        val allCodes = FeatureCatalog.categories.flatMap { it.features }.map { it.code }
        assertEquals(208, allCodes.size)
        assertEquals(208, allCodes.toSet().size)
    }

    @Test
    fun roomMigration1To2CreatesReminderSchedulesAndPreservesMemories() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE memories (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `key` TEXT NOT NULL, value TEXT NOT NULL, category TEXT NOT NULL, timestamp INTEGER NOT NULL)"
                    )
                    db.execSQL(
                        "INSERT INTO memories (`key`, value, category, timestamp) VALUES ('Bike', 'TN09', 'PERSONAL', 12345)"
                    )
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val db = helper.writableDatabase
        JavriesDatabase.MIGRATION_1_2.migrate(db)

        val memCursor = db.query("SELECT `key`, value FROM memories")
        assertTrue(memCursor.moveToFirst())
        assertEquals("Bike", memCursor.getString(0))
        assertEquals("TN09", memCursor.getString(1))
        memCursor.close()

        db.execSQL(
            "INSERT INTO reminder_schedules (label, hour, minute, repeatDaily, enabled, timestamp) VALUES ('Morning', 8, 0, 1, 1, 99999)"
        )
        val schedCursor = db.query("SELECT label, hour FROM reminder_schedules")
        assertTrue(schedCursor.moveToFirst())
        assertEquals("Morning", schedCursor.getString(0))
        assertEquals(8, schedCursor.getInt(1))
        schedCursor.close()
        helper.close()
    }

    @Test
    fun ultronAgentCoreDetectsProtocolsAndParsesMultiStepPlans() {
        val core = UltronAgentCore()
        assertEquals(UltronProtocol.NIGHT, core.detectProtocol("Activate night protocol"))
        assertEquals(UltronProtocol.MORNING, core.detectProtocol("Start morning protocol"))
        assertEquals(UltronProtocol.STEALTH, core.detectProtocol("Enable stealth mode"))
        assertEquals(UltronProtocol.DEEP_WORK, core.detectProtocol("Run deep work protocol"))
        assertEquals(UltronProtocol.FULL_DIAGNOSTIC, core.detectProtocol("Run ultron diagnostic"))
        assertTrue(core.looksMultiStep("Turn on flashlight and set alarm for 7 am"))

        val json = """
            ```json
            {"goalSummary":"Setting up your workspace.","steps":[{"action":"FLASHLIGHT_ON","description":"Enable torch"},{"action":"SET_TIMER","numberValue":600,"description":"10 minute timer"}]}
            ```
        """.trimIndent()
        val plan = core.parsePlanJson(json)
        assertTrue(plan != null)
        assertTrue(plan!!.goalSummary.startsWith("HI BOSS"))
        assertEquals(2, plan.steps.size)
        assertEquals("FLASHLIGHT_ON", plan.steps[0].action)
        assertEquals(600, plan.steps[1].numberValue)
    }

    @Test
    fun ultronWatchdogEmitsDeduplicatedHardwareAndNetworkAlerts() {
        val watchdog = UltronWatchdog(cooldownMs = 60_000L)
        val stressed = DeviceTelemetry(
            batteryPercent = 12,
            isCharging = false,
            batteryTempC = 43.5f,
            ramUsedPercent = 91,
            storageFreeGb = 1,
            isConnected = true,
            networkStatus = "Wi-Fi",
        )
        val first = watchdog.evaluate(stressed, nowMs = 1_000L)
        val codes = first.map { it.code }.toSet()
        assertTrue("BATTERY_LOW" in codes)
        assertTrue("THERMAL_HIGH" in codes)
        assertTrue("RAM_HIGH" in codes)
        assertTrue("STORAGE_LOW" in codes)

        // Within cooldown: no duplicate hardware alerts
        val repeat = watchdog.evaluate(stressed, nowMs = 5_000L)
        assertTrue(repeat.isEmpty())

        // Real network drop triggers NET_OFFLINE immediately
        val offline = watchdog.evaluate(stressed.copy(isConnected = false, networkStatus = "Offline"), nowMs = 6_000L)
        assertEquals(1, offline.size)
        assertEquals("NET_OFFLINE", offline.first().code)
    }

    @Test
    fun scienceEngineEvaluatesExpressionsPercentagesAndErrorsSafely() {
        assertTrue(ScienceEngine.looksLikeMath("2 + 3 * 4"))
        assertEquals("14", ScienceEngine.evaluateQuery("2 + 3 * 4").getOrThrow())
        assertEquals("37", ScienceEngine.evaluateQuery("Calculate sqrt(144) + 25").getOrThrow())
        assertEquals("30", ScienceEngine.evaluateQuery("15% of 200").getOrThrow())
        assertEquals("1", ScienceEngine.evaluateQuery("sin(90)").getOrThrow())
        assertTrue(ScienceEngine.evaluateQuery("10 / 0").isFailure)
    }

    @Test
    fun predictiveEnginePrioritizesUrgentTasksAndScoresHealth() {
        val tasks = listOf(
            TaskEntry(id = 1, title = "Organize desktop notes", type = "NOTE", isCompleted = false, timestamp = 1L),
            TaskEntry(id = 2, title = "Urgent exam deadline today", type = "TASK", isCompleted = false, timestamp = 2L),
            TaskEntry(id = 3, title = "Team meeting call", type = "TASK", isCompleted = false, timestamp = 3L),
            TaskEntry(id = 4, title = "Completed urgent task", type = "TASK", isCompleted = true, timestamp = 4L),
        )
        val ranked = PredictiveEngine.prioritizeTasks(tasks)
        assertEquals(3, ranked.size)
        assertEquals(2L, ranked.first().task.id)
        assertEquals("CRITICAL", ranked.first().tier)
        assertEquals("HIGH", ranked[1].tier)

        val stressed = DeviceTelemetry(
            batteryPercent = 12,
            isCharging = false,
            batteryTempC = 43.0f,
            ramUsedPercent = 90,
            storageFreeGb = 1,
            isConnected = false,
            networkStatus = "Offline",
        )
        val report = PredictiveEngine.analyze(stressed, tasks, hubStatus = "OFFLINE")
        assertTrue("Expected degraded readiness score below 50, got ${report.healthScore}", report.healthScore < 50)
        assertTrue(report.recommendations.isNotEmpty())
        val summary = PredictiveEngine.buildSuitDiagnosticSummary(stressed, tasks, "OFFLINE")
        assertTrue(summary.contains("System Readiness ${report.healthScore}/100"))
    }

    @Test
    fun ironManCapabilitiesContains11DomainsAnd71UniqueFeatures() {
        assertEquals(11, IronManCapabilities.domains.size)
        assertEquals(71, IronManCapabilities.totalCount)
        val numbers = IronManCapabilities.domains.flatMap { it.items }.map { it.number }
        assertEquals((1..71).toList(), numbers)
    }

    @Test
    fun androidControlActionsAndPlannerSupportWorkSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = DeviceController(context)
        val core = UltronAgentCore()

        // Accessibility defaults cleanly to disabled until user enables it
        assertEquals(false, JavriesAccessibilityService.isEnabled(context))

        // Media & ringer helpers return honest human-readable feedback without crashing
        assertTrue(controller.controlMedia("PAUSE").contains("Paused"))
        assertTrue(controller.controlMedia("NEXT").contains("next"))
        assertTrue(controller.setRingerMode("VIBRATE").isNotBlank())

        // Multi-step Android app control detection & parsing
        assertTrue(core.looksMultiStep("Open YouTube and scroll down"))
        assertTrue(core.looksMultiStep("Pause music and take screenshot"))
        val json = """
            {"goalSummary":"Controlling Android.","steps":[{"action":"OPEN_APP","target":"youtube"},{"action":"SCROLL_DOWN"},{"action":"TAKE_SCREENSHOT"},{"action":"MEDIA_CONTROL","target":"PAUSE"}]}
        """.trimIndent()
        val plan = core.parsePlanJson(json)
        assertTrue(plan != null)
        assertEquals(4, plan!!.steps.size)
        assertEquals("SCROLL_DOWN", plan.steps[1].action)
        assertEquals("TAKE_SCREENSHOT", plan.steps[2].action)
    }
}
