package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.ai.JavriesAiDecision
import com.example.data.ai.JavriesAiService
import com.example.data.cloud.JavriesCloudRepository
import com.example.data.local.ActivityLogEntry
import com.example.data.local.ConversationEntry
import com.example.data.local.IotNodeEntry
import com.example.data.local.JavriesDatabase
import com.example.data.local.JavriesRepository
import com.example.data.local.MemoryEntry
import com.example.data.local.ReminderScheduleEntry
import com.example.data.local.TaskEntry
import com.example.agent.AgentPlan
import com.example.agent.PredictiveEngine
import com.example.agent.ScienceEngine
import com.example.agent.UltronAgentCore
import com.example.agent.UltronWatchdog
import com.example.control.JavriesAccessibilityService
import com.example.device.DeviceController
import com.example.device.RelayOutcome
import com.example.reminder.ReminderScheduler
import com.example.voice.VoiceEngine
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

class JavriesViewModel(
    appContext: Context,
    private val cloudRepository: JavriesCloudRepository,
    private val currentUserId: String,
    userEmail: String = "",
) : ViewModel() {
    private val tag = "JavriesViewModel"
    private val context = appContext.applicationContext
    private val repository = JavriesRepository(JavriesDatabase.getInstance(context).javriesDao())
    private val deviceController = DeviceController(context)
    private val aiService = JavriesAiService()
    private val ultronCore = UltronAgentCore()
    private val watchdog = UltronWatchdog()

    private val isCloudSignedIn: Boolean
        get() = currentUserId.isNotBlank()

    private val _uiState = MutableStateFlow(
        JavriesUiState(
            userEmail = userEmail,
            cloudSyncLabel = if (currentUserId.isNotBlank()) "CLOUD SYNC" else "LOCAL VAULT",
        )
    )
    val uiState: StateFlow<JavriesUiState> = _uiState.asStateFlow()

    private var hasGreeted = false
    private val memoryCloudIds = ConcurrentHashMap<Long, String>()
    private val taskCloudIds = ConcurrentHashMap<Long, String>()
    private val scheduleCloudIds = ConcurrentHashMap<Long, String>()
    private var lastSensorEnvReading: String = ""
    private var lastSensorDoorReading: String = ""

    private fun stableSyntheticId(cloudId: String): Long =
        (cloudId.hashCode().toLong() and 0x7FFFFFFFL).coerceAtLeast(1L)

    private val voiceEngine = VoiceEngine(
        context = context,
        onTranscript = { handleVoiceTranscript(it) },
        onListeningChanged = { listening ->
            _uiState.update { state ->
                val nextOrb = when {
                    listening -> OrbState.LISTENING
                    state.orbState == OrbState.LISTENING -> {
                        if (state.offlineMode || !state.telemetry.isConnected) OrbState.OFFLINE else OrbState.IDLE
                    }
                    else -> state.orbState
                }
                state.copy(orbState = nextOrb)
            }
        },
        onSpeakingChanged = { speaking ->
            _uiState.update { state ->
                val nextOrb = when {
                    speaking -> OrbState.SPEAKING
                    state.pendingConfirmation != null -> OrbState.ALERT
                    state.orbState == OrbState.SPEAKING -> {
                        if (state.offlineMode || !state.telemetry.isConnected) OrbState.OFFLINE else OrbState.IDLE
                    }
                    else -> state.orbState
                }
                state.copy(orbState = nextOrb)
            }
        },
        onError = { message ->
            _uiState.update { it.copy(statusBanner = message, errorDetail = message) }
        },
    )

    init {
        deviceController.startSensors()

        viewModelScope.launch {
            repository.seedIotNodesIfEmpty()
            repository.log("CORE", "JAVRIES voice agent booted", "OK")
            if (isCloudSignedIn) {
                cloudRepository.seedDefaultIotNodesIfMissing()
                cloudRepository.logActivity("CORE", "JAVRIES session started", "OK")
            }
        }

        // Collect local Room streams as instant offline baseline.
        viewModelScope.launch {
            combine(
                repository.memories,
                repository.conversations,
                repository.tasks,
                repository.logs,
                repository.iotNodes,
                repository.schedules,
            ) { arr ->
                @Suppress("UNCHECKED_CAST")
                val memories = arr[0] as List<MemoryEntry>
                @Suppress("UNCHECKED_CAST")
                val conversations = arr[1] as List<ConversationEntry>
                @Suppress("UNCHECKED_CAST")
                val tasks = arr[2] as List<TaskEntry>
                @Suppress("UNCHECKED_CAST")
                val logs = arr[3] as List<ActivityLogEntry>
                @Suppress("UNCHECKED_CAST")
                val nodes = arr[4] as List<IotNodeEntry>
                @Suppress("UNCHECKED_CAST")
                val schedules = arr[5] as List<ReminderScheduleEntry>
                Tuple6(memories, conversations, tasks, logs, nodes, schedules)
            }.collect { (memories, conversations, tasks, logs, nodes, schedules) ->
                _uiState.update { state ->
                    if (state.cloudSyncLabel == "CLOUD SYNC") {
                        state
                    } else {
                        state.copy(
                            memories = memories,
                            conversations = conversations,
                            tasks = tasks,
                            logs = logs,
                            iotNodes = nodes,
                            schedules = schedules,
                        )
                    }
                }
            }
        }

        // Load persisted Smart Home Hub URL and auto-connect periodically.
        val savedHubUrl = deviceController.getHubBaseUrl()
        _uiState.update {
            it.copy(
                hubBaseUrl = savedHubUrl,
                hubStatus = if (savedHubUrl.isBlank()) "NOT CONFIGURED" else "SEARCHING",
            )
        }
        viewModelScope.launch {
            while (true) {
                val url = _uiState.value.hubBaseUrl
                if (url.isNotBlank()) {
                    probeHubInternal(url, announce = false)
                }
                delay(25_000L)
            }
        }

        // Observe authenticated user's Firestore cloud collections with two-tier CancellationException unwrapping.
        if (isCloudSignedIn) {
            observeCloudStreams()
        }

        viewModelScope.launch {
            voiceEngine.amplitude.collect { amp ->
                _uiState.update { it.copy(audioAmplitude = amp) }
            }
        }
        viewModelScope.launch {
            voiceEngine.partialText.collect { partial ->
                _uiState.update { it.copy(partialTranscript = partial) }
            }
        }

        viewModelScope.launch {
            while (true) {
                val snap = deviceController.refreshTelemetry()
                val alerts = watchdog.evaluate(snap)
                _uiState.update { state ->
                    val offline = state.offlineMode || !snap.isConnected
                    val orb = if (offline && state.orbState == OrbState.IDLE) OrbState.OFFLINE else state.orbState
                    val banner = alerts.firstOrNull()?.message ?: state.statusBanner
                    state.copy(telemetry = snap, orbState = orb, statusBanner = banner)
                }
                for (alert in alerts) {
                    repository.log("WATCHDOG", alert.message, alert.severity)
                    if (isCloudSignedIn) {
                        cloudRepository.logActivity("WATCHDOG", alert.message, alert.severity)
                    }
                    if (hasGreeted && _uiState.value.voiceRepliesEnabled &&
                        _uiState.value.orbState != OrbState.SPEAKING &&
                        (alert.code == "BATTERY_LOW" || alert.code == "THERMAL_HIGH" ||
                            alert.code == "NET_OFFLINE" || alert.code == "NET_ONLINE")
                    ) {
                        voiceEngine.speak(alert.message, "EN")
                    }
                }
                delay(4_000L)
            }
        }

        viewModelScope.launch {
            delay(650L)
            if (!hasGreeted) {
                hasGreeted = true
                val greeting = buildBootGreeting()
                _uiState.update { it.copy(lastJavriesReply = greeting) }
                // Play the Doom intro clip, then speak the full live English briefing aloud
                voiceEngine.playRawClip(R.raw.javries_intro) {
                    if (_uiState.value.voiceRepliesEnabled) {
                        voiceEngine.speak(greeting, "EN")
                    }
                }
            }
        }
    }

    private fun observeCloudStreams() {
        viewModelScope.launch {
            cloudRepository.observeMemories(currentUserId)
                .catch { error -> handleStreamError("memories", error) }
                .collect { items ->
                    val freshMap = HashMap<Long, String>(items.size)
                    val mapped = items.map { item ->
                        val syntheticId = stableSyntheticId(item.id)
                        freshMap[syntheticId] = item.id
                        MemoryEntry(
                            id = syntheticId,
                            key = item.key,
                            value = item.value,
                            category = item.category,
                            timestamp = item.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                        )
                    }
                    memoryCloudIds.clear()
                    memoryCloudIds.putAll(freshMap)
                    _uiState.update { it.copy(memories = mapped, cloudSyncLabel = "CLOUD SYNC") }
                }
        }

        viewModelScope.launch {
            cloudRepository.observeTasks(currentUserId)
                .catch { error -> handleStreamError("tasks", error) }
                .collect { items ->
                    val freshMap = HashMap<Long, String>(items.size)
                    val mapped = items.map { item ->
                        val syntheticId = stableSyntheticId(item.id)
                        freshMap[syntheticId] = item.id
                        TaskEntry(
                            id = syntheticId,
                            title = item.title,
                            type = item.type,
                            isCompleted = item.completed,
                            timestamp = item.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                        )
                    }
                    taskCloudIds.clear()
                    taskCloudIds.putAll(freshMap)
                    _uiState.update { it.copy(tasks = mapped, cloudSyncLabel = "CLOUD SYNC") }
                }
        }

        viewModelScope.launch {
            cloudRepository.observeIotNodes(currentUserId)
                .catch { error -> handleStreamError("iot_nodes", error) }
                .collect { items ->
                    if (items.isNotEmpty()) {
                        val mapped = items.map { node ->
                            IotNodeEntry(
                                nodeId = node.id,
                                name = node.name,
                                type = node.type,
                                channel = node.channel.toInt(),
                                isOn = node.active,
                                endpointUrl = node.endpointUrl,
                                reading = node.reading,
                                updatedAt = node.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                            )
                        }
                        _uiState.update { it.copy(iotNodes = mapped, cloudSyncLabel = "CLOUD SYNC") }
                    }
                }
        }

        viewModelScope.launch {
            cloudRepository.observeLogs(currentUserId)
                .catch { error -> handleStreamError("activity_logs", error) }
                .collect { items ->
                    val mapped = items.mapIndexed { idx, log ->
                        ActivityLogEntry(
                            id = idx.toLong() + 1L,
                            module = log.module,
                            action = log.action,
                            status = log.status,
                            timestamp = log.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                        )
                    }
                    _uiState.update { it.copy(logs = mapped, cloudSyncLabel = "CLOUD SYNC") }
                }
        }

        viewModelScope.launch {
            cloudRepository.observeConversations(currentUserId)
                .catch { error -> handleStreamError("conversations", error) }
                .collect { items ->
                    val mapped = items.mapIndexed { idx, msg ->
                        ConversationEntry(
                            id = idx.toLong() + 1L,
                            role = msg.role,
                            message = msg.message,
                            language = msg.language,
                            timestamp = msg.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                        )
                    }
                    _uiState.update { it.copy(conversations = mapped, cloudSyncLabel = "CLOUD SYNC") }
                }
        }

        viewModelScope.launch {
            cloudRepository.observeSchedules(currentUserId)
                .catch { error -> handleStreamError("schedules", error) }
                .collect { items ->
                    val freshMap = HashMap<Long, String>(items.size)
                    val mapped = items.map { item ->
                        val syntheticId = stableSyntheticId(item.id)
                        freshMap[syntheticId] = item.id
                        val entry = ReminderScheduleEntry(
                            id = syntheticId,
                            label = item.label,
                            hour = item.hour.toInt(),
                            minute = item.minute.toInt(),
                            repeatDaily = item.repeatDaily,
                            enabled = item.enabled,
                            timestamp = item.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                        )
                        val reqId = syntheticId.toInt()
                        if (item.enabled) {
                            ReminderScheduler.scheduleBriefing(
                                context = context,
                                requestId = reqId,
                                label = item.label,
                                hour = item.hour.toInt(),
                                minute = item.minute.toInt(),
                                repeatDaily = item.repeatDaily,
                            )
                        } else {
                            ReminderScheduler.cancelBriefing(context, reqId)
                        }
                        entry
                    }
                    scheduleCloudIds.clear()
                    scheduleCloudIds.putAll(freshMap)
                    _uiState.update { it.copy(schedules = mapped, cloudSyncLabel = "CLOUD SYNC") }
                }
        }
    }

    private suspend fun handleStreamError(stream: String, error: Throwable) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        Log.w(tag, "Cloud stream error on $stream", root)
        _uiState.update {
            it.copy(
                cloudSyncLabel = "LOCAL CACHE",
                statusBanner = root.localizedMessage ?: "Cloud sync unavailable; using offline cache.",
            )
        }
    }

    private fun ensureHiBoss(reply: String): String {
        val trimmed = reply.trim()
        if (trimmed.isEmpty()) return "HI BOSS — Ready for your next command."
        return if (trimmed.startsWith("HI BOSS", ignoreCase = true)) {
            "HI BOSS" + trimmed.substring(7)
        } else {
            "HI BOSS — $trimmed"
        }
    }

    private fun buildBootGreeting(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val salutation = when {
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            else -> "Good evening"
        }
        val telemetry = deviceController.refreshTelemetry()
        return ensureHiBoss("$salutation. Systems online and ready in English. Battery at ${telemetry.batteryPercent} percent.")
    }

    fun onMicPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(hasMicPermission = granted) }
        if (granted) {
            voiceEngine.setContinuousMode(true)
            viewModelScope.launch {
                delay(2_200L)
                if (_uiState.value.orbState != OrbState.SPEAKING) {
                    voiceEngine.startListening()
                }
            }
        } else {
            _uiState.update {
                it.copy(
                    statusBanner = "Grant microphone access for hands-free voice control.",
                    orbState = OrbState.ERROR,
                )
            }
        }
    }

    fun onOrbTapped() {
        deviceController.hapticPulse()
        val state = _uiState.value
        if (state.isSessionLocked) {
            requestDeviceCredentialUnlock()
            return
        }
        if (state.orbState == OrbState.SPEAKING) {
            voiceEngine.stopSpeaking()
            if (state.hasMicPermission) voiceEngine.startListening()
            return
        }
        if (state.hasMicPermission) {
            voiceEngine.startListening()
        }
    }

    fun openLens(lens: VoiceLens) {
        deviceController.hapticPulse()
        _uiState.update { it.copy(activeLens = lens) }
    }

    fun dismissLens() {
        _uiState.update { it.copy(activeLens = VoiceLens.NONE, pendingConfirmation = null) }
    }

    fun onChatInputChanged(text: String) {
        _uiState.update { it.copy(chatInputText = text) }
    }

    fun setChatMode(mode: String) {
        val normalized = if (mode.equals("CODE", ignoreCase = true)) "CODE" else "CHAT"
        _uiState.update { it.copy(chatMode = normalized) }
    }

    fun toggleLanguage() {
        // English-only mode enforced
        _uiState.update { it.copy(language = "EN") }
        voiceEngine.setLanguage("EN")
    }

    fun toggleVoiceReplies() {
        val next = !_uiState.value.voiceRepliesEnabled
        _uiState.update { it.copy(voiceRepliesEnabled = next) }
        if (!next) {
            voiceEngine.stopSpeaking()
        }
    }

    fun speakMessage(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        voiceEngine.speak(cleaned, "EN")
    }

    fun clearChat() {
        voiceEngine.stopSpeaking()
        _uiState.update {
            it.copy(
                streamingReply = "",
                visionPreviewBitmap = null,
                visionSummary = "",
                visionBusy = false,
                errorDetail = "",
                statusBanner = "",
                lastJavriesReply = "HI BOSS — New chat ready. Ask me anything.",
            )
        }
        viewModelScope.launch {
            repository.clearConversations()
            recordLog("CHAT", "Started new chat session", "OK")
        }
    }

    fun regenerateLastResponse() {
        val lastUserMsg = _uiState.value.conversations
            .firstOrNull { it.role.equals("USER", ignoreCase = true) }
            ?.message
            ?.trim()
            .orEmpty()
        if (lastUserMsg.isNotEmpty()) {
            handleVoiceTranscript(lastUserMsg)
        }
    }

    fun stopSpeaking() {
        voiceEngine.stopSpeaking()
        _uiState.update {
            it.copy(
                orbState = if (it.offlineMode || !it.telemetry.isConnected) OrbState.OFFLINE else OrbState.IDLE,
                streamingReply = "",
            )
        }
    }

    fun submitChatMessage(rawText: String = _uiState.value.chatInputText) {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return
        _uiState.update { it.copy(chatInputText = "") }
        handleVoiceTranscript(cleaned)
    }

    fun lockVault() {
        voiceEngine.stopSpeaking()
        _uiState.update { it.copy(isSessionLocked = true, activeLens = VoiceLens.NONE) }
        viewModelScope.launch {
            recordLog("SECURITY", "JAVRIES vault locked", "OK")
        }
    }

    fun requestDeviceCredentialUnlock() {
        _uiState.update { it.copy(requestDeviceUnlockTick = it.requestDeviceUnlockTick + 1) }
    }

    fun onDeviceCredentialUnlocked() {
        _uiState.update { it.copy(isSessionLocked = false) }
        speakAndDisplay("Identity verified. Vault unlocked and ready, sir.")
        viewModelScope.launch {
            recordLog("SECURITY", "Vault unlocked via device credentials", "OK")
        }
    }

    fun openSecuritySettings() {
        deviceController.openSecuritySettings()
    }

    fun setHubBaseUrl(rawUrl: String) {
        val normalized = deviceController.setHubBaseUrl(rawUrl)
        _uiState.update {
            it.copy(
                hubBaseUrl = normalized,
                hubStatus = if (normalized.isBlank()) "NOT CONFIGURED" else "SEARCHING",
            )
        }
        viewModelScope.launch {
            for (ch in 1..4) {
                val nodeId = "relay_$ch"
                val endpoint = deviceController.relayUrlForChannel(normalized, ch)
                repository.setIotEndpoint(nodeId, endpoint)
                if (isCloudSignedIn) {
                    cloudRepository.updateIotNodeEndpointAndReading(nodeId, endpointUrl = endpoint)
                }
            }
            if (normalized.isNotBlank()) {
                probeHubInternal(normalized, announce = true)
            } else {
                speakAndDisplay("Smart home hub address cleared.")
            }
        }
    }

    fun probeHubNow() {
        val url = _uiState.value.hubBaseUrl
        if (url.isBlank()) {
            speakAndDisplay("Enter your ESP32 or Raspberry Pi hub IP first to auto-connect.")
            return
        }
        _uiState.update { it.copy(hubStatus = "SEARCHING") }
        viewModelScope.launch {
            probeHubInternal(url, announce = true)
        }
    }

    private suspend fun probeHubInternal(baseUrl: String, announce: Boolean) {
        val result = deviceController.probeAndReadHub(baseUrl)
        _uiState.update { state ->
            state.copy(
                hubStatus = result.status,
                statusBanner = if (announce) result.detail else state.statusBanner,
            )
        }
        if (!result.tempReading.isNullOrBlank() && result.tempReading != lastSensorEnvReading) {
            lastSensorEnvReading = result.tempReading
            repository.setIotReading("sensor_env", result.tempReading)
            if (isCloudSignedIn) {
                cloudRepository.updateIotNodeEndpointAndReading("sensor_env", reading = result.tempReading)
            }
        }
        if (!result.doorReading.isNullOrBlank() && result.doorReading != lastSensorDoorReading) {
            lastSensorDoorReading = result.doorReading
            repository.setIotReading("sensor_door", result.doorReading)
            if (isCloudSignedIn) {
                cloudRepository.updateIotNodeEndpointAndReading("sensor_door", reading = result.doorReading)
            }
        }
        if (announce) {
            recordLog("IOT", result.detail, if (result.status == "CONNECTED") "OK" else "OFFLINE")
            speakAndDisplay(
                if (result.status == "CONNECTED") {
                    "Smart home hub connected automatically at $baseUrl."
                } else {
                    "Unable to reach smart home hub at $baseUrl right now. Check Wi-Fi."
                }
            )
        }
    }

    fun toggleAllRelays(turnOn: Boolean) {
        viewModelScope.launch {
            val relays = _uiState.value.iotNodes.filter { it.channel in 1..4 }
            var confirmed = 0
            var localOnly = 0
            var failed = 0
            for (node in relays) {
                val res = deviceController.triggerIotRelay(node.endpointUrl, turnOn)
                when (res.outcome) {
                    RelayOutcome.HARDWARE_CONFIRMED -> {
                        confirmed++
                        repository.setIotState(node.nodeId, turnOn)
                        if (isCloudSignedIn) {
                            cloudRepository.updateIotNodeActive(node.nodeId, turnOn)
                        }
                    }
                    RelayOutcome.LOCAL_ONLY_NO_HUB -> {
                        localOnly++
                        repository.setIotState(node.nodeId, turnOn)
                        if (isCloudSignedIn) {
                            cloudRepository.updateIotNodeActive(node.nodeId, turnOn)
                        }
                    }
                    RelayOutcome.FAILED -> failed++
                }
            }
            val verb = if (turnOn) "ON" else "OFF"
            val summary = when {
                failed > 0 -> "$confirmed confirmed $verb, $failed failed to respond. Failed relays were NOT changed."
                localOnly > 0 -> "No hub IP configured. $localOnly relay previews toggled $verb locally (hardware not switched)."
                else -> "All $confirmed smart home relays confirmed $verb by hardware."
            }
            recordLog("IOT", "ALL RELAYS -> $verb ($confirmed ok, $localOnly local, $failed failed)", if (failed > 0) "ERROR" else "OK")
            speakAndDisplay(summary)
        }
    }

    fun scheduleDailyBriefing(label: String, hour: Int, minute: Int, repeatDaily: Boolean = true) {
        val cleanLabel = label.trim().ifBlank { "Daily Task Briefing" }
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        viewModelScope.launch {
            // Persist locally so BootRescheduleReceiver can restore after reboot even offline.
            val localId = repository.addSchedule(cleanLabel, h, m, repeatDaily)
            val shouldScheduleLocally = if (isCloudSignedIn) {
                cloudRepository.addSchedule(cleanLabel, h, m, repeatDaily).isFailure
            } else {
                true
            }
            if (shouldScheduleLocally) {
                // Only schedule using localId if cloud listener will not emit & schedule this item.
                ReminderScheduler.scheduleBriefing(
                    context = context,
                    requestId = localId.toInt(),
                    label = cleanLabel,
                    hour = h,
                    minute = m,
                    repeatDaily = repeatDaily,
                )
            }
            val timeStr = String.format(Locale.US, "%02d:%02d", h, m)
            recordLog("TASK", "Scheduled call briefing '$cleanLabel' at $timeStr", "OK")
            speakAndDisplay("Briefing call '$cleanLabel' scheduled for $timeStr.")
        }
    }

    fun toggleSchedule(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            val cloudId = scheduleCloudIds[id]
            val item = _uiState.value.schedules.firstOrNull { it.id == id }
            if (isCloudSignedIn && !cloudId.isNullOrBlank()) {
                cloudRepository.updateScheduleEnabled(cloudId, enabled)
            } else {
                repository.toggleSchedule(id, enabled)
            }
            if (item != null) {
                val reqId = id.toInt()
                if (enabled) {
                    ReminderScheduler.scheduleBriefing(
                        context = context,
                        requestId = reqId,
                        label = item.label,
                        hour = item.hour,
                        minute = item.minute,
                        repeatDaily = item.repeatDaily,
                    )
                } else {
                    ReminderScheduler.cancelBriefing(context, reqId)
                }
            }
        }
    }

    fun deleteSchedule(id: Long) {
        viewModelScope.launch {
            val cloudId = scheduleCloudIds[id]
            ReminderScheduler.cancelBriefing(context, id.toInt())
            if (isCloudSignedIn && !cloudId.isNullOrBlank()) {
                cloudRepository.deleteSchedule(cloudId)
            } else {
                repository.deleteSchedule(id)
            }
            recordLog("TASK", "Deleted briefing schedule #$id", "OK")
        }
    }

    fun triggerIncomingBriefing(label: String = "Daily Task Briefing") {
        deviceController.hapticPulse()
        _uiState.update { it.copy(incomingBriefingLabel = label) }
        viewModelScope.launch {
            recordLog("TASK", "Incoming briefing call: $label", "OK")
        }
    }

    fun answerIncomingBriefing() {
        val label = _uiState.value.incomingBriefingLabel ?: "Daily Task Briefing"
        _uiState.update { it.copy(incomingBriefingLabel = null, activeLens = VoiceLens.MEMORY) }
        val briefingText = buildTodayTasksBriefing(label)
        _uiState.update { it.copy(lastJavriesReply = briefingText) }
        viewModelScope.launch {
            repository.recordMessage("JAVRIES", briefingText, _uiState.value.language)
            if (isCloudSignedIn) {
                cloudRepository.recordMessage("JAVRIES", briefingText, _uiState.value.language)
            }
        }
        voiceEngine.playRawClip(R.raw.javries_intro) {
            if (_uiState.value.voiceRepliesEnabled) {
                voiceEngine.speak(briefingText, "EN")
            }
        }
    }

    fun dismissIncomingBriefing() {
        _uiState.update { it.copy(incomingBriefingLabel = null) }
        viewModelScope.launch {
            recordLog("TASK", "Briefing call declined", "OK")
        }
    }

    private fun buildTodayTasksBriefing(label: String): String {
        val pending = _uiState.value.tasks.filter { !it.isCompleted }
        val telemetry = deviceController.refreshTelemetry()
        return if (pending.isEmpty()) {
            "$label. You have zero pending tasks today, sir. Battery is at ${telemetry.batteryPercent} percent. Smart home hub is ${_uiState.value.hubStatus.lowercase()}."
        } else {
            val top = pending.take(6).mapIndexed { i, t -> "${i + 1}, ${t.title}" }.joinToString(". ")
            "$label. You have ${pending.size} pending task${if (pending.size == 1) "" else "s"}. $top. Battery is at ${telemetry.batteryPercent} percent."
        }
    }

    fun triggerVisionPicker() {
        _uiState.update {
            it.copy(
                activeLens = VoiceLens.VISION,
                openVisionPickerTick = it.openVisionPickerTick + 1,
            )
        }
    }

    fun analyzeSelectedImage(bitmap: Bitmap) {
        val state = _uiState.value
        _uiState.update {
            it.copy(
                activeLens = VoiceLens.VISION,
                visionPreviewBitmap = bitmap,
                visionBusy = true,
                visionSummary = "Scanning image...",
                orbState = OrbState.THINKING,
            )
        }
        viewModelScope.launch {
            recordLog("VISION", "Analyzing selected image", "OK")
            val result = aiService.analyzeImage(
                bitmap = bitmap,
                prompt = "Identify the key objects, read any visible text/OCR, QR or document meaning, and summarize clearly.",
                preferredLanguage = state.language,
            )
            result.onSuccess { summary ->
                _uiState.update {
                    it.copy(
                        visionBusy = false,
                        visionSummary = summary,
                        lastJavriesReply = summary,
                    )
                }
                speakAndDisplay(summary, state.language)
            }.onFailure { err ->
                val message = err.localizedMessage ?: "Vision analysis failed."
                _uiState.update {
                    it.copy(
                        visionBusy = false,
                        visionSummary = message,
                        errorDetail = message,
                        orbState = OrbState.ERROR,
                    )
                }
                voiceEngine.speak("Vision analysis encountered an error. $message", state.language)
            }
        }
    }

    fun toggleTaskById(id: Long, done: Boolean) {
        viewModelScope.launch {
            val cloudId = taskCloudIds[id]
            if (isCloudSignedIn && !cloudId.isNullOrBlank()) {
                cloudRepository.updateTaskCompleted(cloudId, done)
            } else {
                repository.toggleTask(id, done)
            }
        }
    }

    fun deleteMemoryById(id: Long) {
        viewModelScope.launch {
            val cloudId = memoryCloudIds[id]
            if (isCloudSignedIn && !cloudId.isNullOrBlank()) {
                cloudRepository.deleteMemory(cloudId)
            } else {
                repository.deleteMemoryById(id)
            }
            recordLog("MEMORY", "Deleted vault entry #$id", "OK")
        }
    }

    fun toggleIotNode(nodeId: String, turnOn: Boolean) {
        viewModelScope.launch {
            val node = _uiState.value.iotNodes.firstOrNull { it.nodeId == nodeId } ?: return@launch
            val result = deviceController.triggerIotRelay(node.endpointUrl, turnOn)
            when (result.outcome) {
                RelayOutcome.HARDWARE_CONFIRMED -> {
                    repository.setIotState(nodeId, turnOn)
                    if (isCloudSignedIn) {
                        cloudRepository.updateIotNodeActive(nodeId, turnOn)
                    }
                    recordLog("IOT", "${node.name} -> ${if (turnOn) "ON" else "OFF"} (confirmed)", "OK")
                    speakAndDisplay("${node.name} confirmed ${if (turnOn) "on" else "off"} by hardware.")
                }
                RelayOutcome.LOCAL_ONLY_NO_HUB -> {
                    repository.setIotState(nodeId, turnOn)
                    if (isCloudSignedIn) {
                        cloudRepository.updateIotNodeActive(nodeId, turnOn)
                    }
                    recordLog("IOT", "${node.name} local preview -> ${if (turnOn) "ON" else "OFF"} (no hub)", "OFFLINE")
                    speakAndDisplay("${node.name} toggled ${if (turnOn) "on" else "off"} locally. Connect a hub IP to control physical hardware.")
                }
                RelayOutcome.FAILED -> {
                    recordLog("IOT", "${node.name} FAILED -> ${result.message}", "ERROR")
                    speakAndDisplay(result.message)
                }
            }
        }
    }

    fun handleVoiceTranscript(rawTranscript: String) {
        val cleaned = rawTranscript.trim()
        if (cleaned.isEmpty()) return

        Log.d(tag, "Voice heard: $cleaned")
        _uiState.update {
            it.copy(
                lastUserTranscript = cleaned,
                partialTranscript = "",
                statusBanner = "",
                errorDetail = "",
                orbState = OrbState.THINKING,
            )
        }

        val pending = _uiState.value.pendingConfirmation
        if (pending != null) {
            val lower = cleaned.lowercase()
            when {
                lower.contains("yes") || lower.contains("confirm") || lower.contains("proceed") ||
                    lower.contains("okay") || lower.contains("ok") -> {
                    _uiState.update { it.copy(pendingConfirmation = null) }
                    viewModelScope.launch {
                        executeAction(pending.action, pending.target, pending.extra, 0)
                    }
                    return
                }
                lower.contains("no") || lower.contains("cancel") || lower.contains("stop") -> {
                    _uiState.update { it.copy(pendingConfirmation = null) }
                    speakAndDisplay("Cancelled.")
                    return
                }
            }
        }

        viewModelScope.launch {
            repository.recordMessage("USER", cleaned, _uiState.value.language)
            if (isCloudSignedIn) {
                cloudRepository.recordMessage("USER", cleaned, _uiState.value.language)
            }

            val localHandled = tryLocalCommand(cleaned)
            if (localHandled) return@launch

            // 1. Named offline-capable Ultron / Iron Man protocols (work with zero internet!)
            val protocol = ultronCore.detectProtocol(cleaned)
            if (protocol != null) {
                val plan = ultronCore.buildProtocolPlan(protocol)
                runAgentPlan(plan)
                return@launch
            }

            val telemetry = deviceController.refreshTelemetry()
            if (_uiState.value.offlineMode || !telemetry.isConnected) {
                _uiState.update { it.copy(orbState = OrbState.OFFLINE) }
                val memoryMatches = repository.searchMemories(cleaned)
                val reply = if (memoryMatches.isNotEmpty()) {
                    val m = memoryMatches.first()
                    "Offline vault match: ${m.key} is ${m.value}."
                } else {
                    "Offline core active. I can still control flashlight, volume, brightness, alarms, apps, relays, time, battery, and local memory."
                }
                speakAndDisplay(reply)
                recordLog("OFFLINE", "Handled locally: $cleaned", "OFFLINE")
                return@launch
            }

            val recentMemories = _uiState.value.memories.take(8)
                .joinToString("; ") { "${it.key}=${it.value}" }
            val activeTasks = _uiState.value.tasks.filter { !it.isCompleted }.take(6)
                .joinToString("; ") { "${it.type}:${it.title}" }
            val recentChat = _uiState.value.conversations.take(6).reversed()
                .joinToString("\n") { "${it.role}: ${it.message}" }

            val contextSummary = """
                Battery: ${telemetry.batteryPercent}% (${if (telemetry.isCharging) "charging" else "discharging"}) | Temp: ${telemetry.batteryTempC}C | RAM used: ${telemetry.ramUsedPercent}% | Storage free: ${telemetry.storageFreeGb}GB | Network: ${telemetry.networkStatus} | Flashlight: ${telemetry.flashlightOn} | Volume: ${telemetry.volumePercent}%
                Smart Home Hub: ${_uiState.value.hubStatus} (${_uiState.value.hubBaseUrl.ifBlank { "not configured" }})
                Active HUD Lens: ${_uiState.value.activeLens.name}
                Saved Memories: ${recentMemories.ifBlank { "none" }}
                Active Tasks/Notes: ${activeTasks.ifBlank { "none" }}
                Briefing Schedules: ${_uiState.value.schedules.size} configured
                Recent Dialogue:
                $recentChat
            """.trimIndent()

            // 2. Multi-step chained autonomous goals (planned online via Gemini)
            if (ultronCore.looksMultiStep(cleaned) && !_uiState.value.offlineMode && telemetry.isConnected) {
                _uiState.update {
                    it.copy(
                        activeLens = VoiceLens.CHAT,
                        streamingReply = "HI BOSS — Planning autonomous execution...",
                        orbState = OrbState.THINKING,
                    )
                }
                val planResult = ultronCore.planMultiStepGoal(cleaned, contextSummary)
                planResult.onSuccess { plan ->
                    runAgentPlan(plan)
                    return@launch
                }.onFailure {
                    _uiState.update { it.copy(streamingReply = "") }
                }
            }

            // 3. Unified ChatGPT-style live streaming response (English only, always starts with HI BOSS)
            val isDeviceControlIntent = listOf(
                "turn on", "turn off", "switch on", "switch off", "open ", "launch ", "dial ", "call ",
                "text ", "send sms", "email ", "alarm", "timer", "remind", "schedule", "brightness",
                "volume", "remember", "forget", "task", "note", "goal", "habit", "navigate", "maps",
                "relay", "smart home", "light", "fan", "plug", "lock",
            ).any { cleaned.lowercase().contains(it) }

            if (!isDeviceControlIntent) {
                // Zero-touch: automatically open the chat view so the live reply is visible hands-free.
                _uiState.update {
                    it.copy(
                        activeLens = VoiceLens.CHAT,
                        streamingReply = "",
                        orbState = OrbState.THINKING,
                    )
                }
                val streamResult = aiService.streamCodeAnswer(
                    prompt = cleaned,
                    preferredLanguage = "EN",
                    contextSummary = contextSummary,
                    onChunk = { partial ->
                        _uiState.update { it.copy(streamingReply = ensureHiBoss(partial)) }
                    },
                )
                streamResult.onSuccess { rawReply ->
                    val finalReply = ensureHiBoss(rawReply)
                    _uiState.update {
                        it.copy(
                            streamingReply = "",
                            lastJavriesReply = finalReply,
                            orbState = if (it.offlineMode || !it.telemetry.isConnected) OrbState.OFFLINE else OrbState.IDLE,
                        )
                    }
                    repository.recordMessage("JAVRIES", finalReply, "EN")
                    if (isCloudSignedIn) {
                        cloudRepository.recordMessage("JAVRIES", finalReply, "EN")
                    }
                    if (_uiState.value.voiceRepliesEnabled) {
                        voiceEngine.speak(finalReply, "EN")
                    }
                }.onFailure { err ->
                    val message = ensureHiBoss(err.localizedMessage ?: "Unable to reach AI core.")
                    _uiState.update {
                        it.copy(
                            streamingReply = "",
                            orbState = OrbState.ERROR,
                            errorDetail = message,
                            statusBanner = message,
                            lastJavriesReply = message,
                        )
                    }
                    recordLog("AI", "Inference error: $message", "ERROR")
                    if (_uiState.value.voiceRepliesEnabled) {
                        voiceEngine.speak(message, "EN")
                    }
                }
                return@launch
            }

            val decisionResult = aiService.processCommand(
                utterance = cleaned,
                preferredLanguage = "EN",
                contextSummary = contextSummary,
            )

            decisionResult.onSuccess { decision ->
                handleAiDecision(decision)
            }.onFailure { err ->
                val message = ensureHiBoss(err.localizedMessage ?: "Unable to reach AI core.")
                _uiState.update {
                    it.copy(
                        orbState = OrbState.ERROR,
                        errorDetail = message,
                        statusBanner = message,
                        lastJavriesReply = message,
                    )
                }
                recordLog("AI", "Inference error: $message", "ERROR")
                if (_uiState.value.voiceRepliesEnabled) {
                    voiceEngine.speak(message, "EN")
                }
            }
        }
    }

    private suspend fun handleAiDecision(decision: JavriesAiDecision) {
        _uiState.update { it.copy(language = "EN") }
        voiceEngine.setLanguage("EN")

        if (decision.needsConfirmation && decision.action != "NONE") {
            val prompt = "Confirm: ${decision.action.replace("_", " ").lowercase()} ${decision.target}. Say yes or cancel."
            _uiState.update {
                it.copy(
                    pendingConfirmation = PendingConfirmation(
                        prompt = prompt,
                        action = decision.action,
                        target = decision.target,
                        extra = decision.extra,
                    ),
                    orbState = OrbState.ALERT,
                )
            }
            speakAndDisplay(prompt, "EN")
            return
        }

        speakAndDisplay(decision.reply, "EN")
        if (decision.action != "NONE") {
            executeAction(decision.action, decision.target, decision.extra, decision.numberValue)
        }
    }

    private suspend fun tryLocalCommand(raw: String): Boolean {
        val text = raw.lowercase()
            .replace("open ultron", "")
            .replace("hey ultron", "")
            .replace("ultron", "")
            .replace("hey javries", "")
            .replace("javries", "")
            .replace("jarvis", "")
            .trim()

        if (text.isEmpty()) {
            val wakeLine = "HI BOSS — Listening. How can I assist?"
            _uiState.update { it.copy(lastJavriesReply = wakeLine) }
            voiceEngine.playRawClip(R.raw.javries_intro) {
                if (_uiState.value.voiceRepliesEnabled) {
                    voiceEngine.speak("Listening, Boss. What do you need?", "EN")
                }
            }
            return true
        }

        if (text == "new chat" || text == "clear chat" || text == "reset chat") {
            clearChat()
            _uiState.update { it.copy(activeLens = VoiceLens.CHAT) }
            return true
        }

        if (text == "close chat" || text == "back to orb" || text == "show orb" || text == "orb mode") {
            dismissLens()
            return true
        }

        if (text == "open chat" || text == "show chat" || text == "open terminal" || text == "chatbot") {
            _uiState.update { it.copy(activeLens = VoiceLens.CHAT) }
            return true
        }

        if (text == "sign out" || text == "log out" || text == "logout") {
            if (!isCloudSignedIn) {
                speakAndDisplay("Sign-in is currently disabled. Running in local vault mode.")
                return true
            }
            speakAndDisplay("Signing out securely.")
            delay(800L)
            _uiState.update { it.copy(signOutTick = it.signOutTick + 1) }
            return true
        }

        if (text.contains("full intro") || text.contains("doom intro") ||
            text.contains("doom voice intro") || text.contains("manifesto") ||
            text.contains("introduce yourself") || text.contains("play intro") ||
            text == "who are you"
        ) {
            val introText = "HI BOSS — I am JAVRIES, your hands-free Iron Man voice agent. All 71 capabilities across 11 domains are online and ready for voice commands."
            _uiState.update { it.copy(lastJavriesReply = introText) }
            voiceEngine.playRawClip(R.raw.javries_intro) {
                if (_uiState.value.voiceRepliesEnabled) {
                    voiceEngine.speak(introText, "EN")
                }
            }
            return true
        }

        // Live voice profile switching
        if (text.contains("deep voice") || text.contains("doom voice")) {
            voiceEngine.setVoiceProfile("DEEP")
            speakAndDisplay("Deep commanding voice profile engaged, sir.")
            return true
        }
        if (text.contains("normal voice")) {
            voiceEngine.setVoiceProfile("NORMAL")
            speakAndDisplay("Standard natural voice profile engaged.")
            return true
        }
        if (text.contains("fast voice")) {
            voiceEngine.setVoiceProfile("FAST")
            speakAndDisplay("High-speed response cadence engaged.")
            return true
        }

        // Report connected AI brain transparently
        if (text.contains("which brain") || text.contains("what brain") ||
            text.contains("which model") || text.contains("what ai")
        ) {
            speakAndDisplay(
                "My primary brain runs on Firebase AI Logic using Gemini 4 Hydrogen, with automatic failover to Gemini 3.5 Flash-Lite, and a local offline SQLite core when disconnected."
            )
            return true
        }

        if (text == "stop" || text == "silence" || text == "quiet" || text.contains("emergency stop")) {
            voiceEngine.stopSpeaking()
            _uiState.update { it.copy(activeLens = VoiceLens.NONE, pendingConfirmation = null) }
            recordLog("SECURITY", "Emergency stop triggered", "OK")
            return true
        }

        if (text == "close" || text == "back" || text == "home" || text == "go home" || text.contains("show orb")) {
            dismissLens()
            speakAndDisplay("Returning to the core.")
            return true
        }

        if ((text.contains("flashlight") || text.contains("torch")) &&
            (text.contains("on") || text.contains("start"))
        ) {
            executeAction("FLASHLIGHT_ON", "", "", 0)
            return true
        }
        if ((text.contains("flashlight") || text.contains("torch")) &&
            (text.contains("off") || text.contains("stop"))
        ) {
            executeAction("FLASHLIGHT_OFF", "", "", 0)
            return true
        }

        if (text.contains("offline mode on") || text.contains("go offline") || text.contains("zero internet")) {
            _uiState.update { it.copy(offlineMode = true, orbState = OrbState.OFFLINE) }
            speakAndDisplay("Zero-internet offline mode engaged. Local controls and memory remain active.")
            return true
        }
        if (text.contains("offline mode off") || text.contains("go online")) {
            _uiState.update { it.copy(offlineMode = false, orbState = OrbState.IDLE) }
            speakAndDisplay("Hybrid cloud AI routing restored.")
            return true
        }

        // Offline scientific calculator (Feature #47)
        val mathBlocked = listOf("relay", "ch-", "wi-fi", "wifi", "alarm", "timer", "call", "dial", "matrix", "protocol", "feature", "phone", "pin", "channel", "open ", "turn ").any { text.contains(it) }
        if (!mathBlocked && ScienceEngine.looksLikeMath(text)) {
            val mathResult = ScienceEngine.evaluateQuery(text)
            if (mathResult.isSuccess) {
                val answer = mathResult.getOrThrow()
                speakAndDisplay("Calculation complete. The answer is $answer.")
                recordLog("SCIENCE", "Solved: $text = $answer", "OK")
                return true
            }
        }

        when {
            text.contains("prioritize my tasks") || text.contains("prioritize tasks") ||
                text.contains("task priority") || text.contains("most important task") -> {
                val ranked = PredictiveEngine.prioritizeTasks(_uiState.value.tasks)
                _uiState.update { it.copy(activeLens = VoiceLens.MEMORY) }
                if (ranked.isEmpty()) {
                    speakAndDisplay("You have zero pending tasks to prioritize, Boss.")
                } else {
                    val topSummary = ranked.take(4).mapIndexed { i, p ->
                        "${i + 1}: ${p.task.title} (${p.tier})"
                    }.joinToString(". ")
                    speakAndDisplay("Top prioritized tasks. $topSummary.")
                }
                return true
            }
            text.contains("suit status") || text.contains("armor diagnostic") ||
                text.contains("armour diagnostic") || text.contains("power core") ||
                text.contains("tactical status") || text.contains("threat scan") ||
                text.contains("predict battery") || text.contains("predictive analysis") ||
                text.contains("suggest next action") || text.contains("what should i focus on") ||
                text.contains("decision support") || text.contains("watchdog status") -> {
                val snap = deviceController.refreshTelemetry()
                _uiState.update { it.copy(activeLens = VoiceLens.STATUS, telemetry = snap) }
                val diagnostic = PredictiveEngine.buildSuitDiagnosticSummary(
                    telemetry = snap,
                    tasks = _uiState.value.tasks,
                    hubStatus = _uiState.value.hubStatus,
                )
                speakAndDisplay(diagnostic)
                recordLog("DIAGNOSTIC", "Suit & predictive scan completed", "OK")
                return true
            }
            text.contains("show matrix") || text.contains("71 features") ||
                text.contains("iron man features") || text.contains("capability matrix") ||
                text.contains("catalogue") || text.contains("catalog") ||
                text.contains("all features") || text.contains("208") ||
                text.contains("feature list") -> {
                _uiState.update { it.copy(activeLens = VoiceLens.CATALOG) }
                speakAndDisplay("Opening the 71-feature J.A.R.V.I.S. capability matrix across 11 domains.")
                return true
            }
            text.contains("show memory") || text.contains("open memory") || text.contains("memory vault") ||
                text.contains("show notes") || text.contains("show tasks") -> {
                _uiState.update { it.copy(activeLens = VoiceLens.MEMORY) }
                speakAndDisplay("Displaying your synced memory vault and active tasks.")
                return true
            }
            text.contains("smart home") || text.contains("relay") || text.contains("iot") ||
                text.contains("robotics") || text.contains("open lab") || text.contains("lab relays") ||
                text.contains("home sensors") -> {
                _uiState.update { it.copy(activeLens = VoiceLens.IOT) }
                speakAndDisplay("Opening smart home four-channel relay and robotics telemetry.")
                return true
            }
            text.contains("activity log") || text.contains("show logs") || text.contains("security log") -> {
                _uiState.update { it.copy(activeLens = VoiceLens.LOGS) }
                speakAndDisplay("Opening security and activity timeline.")
                return true
            }
            text.contains("open vision") || text.contains("scan image") || text.contains("camera assistant") -> {
                triggerVisionPicker()
                speakAndDisplay("Opening vision scanner. Choose an image for object detection and text extraction.")
                return true
            }
            text.contains("system status") || text.contains("phone status") || text.contains("battery status") ||
                text == "status" -> {
                val snap = deviceController.refreshTelemetry()
                _uiState.update { it.copy(activeLens = VoiceLens.STATUS, telemetry = snap) }
                val report = PredictiveEngine.analyze(snap, _uiState.value.tasks, _uiState.value.hubStatus)
                speakAndDisplay(
                    "Readiness ${report.healthScore} out of 100. Battery at ${snap.batteryPercent} percent, RAM usage ${snap.ramUsedPercent} percent, " +
                        "storage free ${snap.storageFreeGb} gigabytes, network ${snap.networkStatus}."
                )
                return true
            }
            text.contains("lock session") || text.contains("session lock") ||
                text.contains("lock vault") || text.contains("lock javries") -> {
                lockVault()
                return true
            }
            text.contains("lock phone") || text.contains("lock screen") -> {
                executeAction("LOCK_SCREEN", "", "", 0)
                return true
            }
            text.contains("call me") || text.contains("brief me") || text.contains("briefing call") -> {
                triggerIncomingBriefing("JAVRIES Live Briefing")
                return true
            }
            text.contains("today's tasks") || text.contains("today tasks") ||
                text.contains("what are my tasks") || text.contains("read tasks") ||
                text.contains("my tasks") -> {
                _uiState.update { it.copy(activeLens = VoiceLens.MEMORY) }
                speakAndDisplay(buildTodayTasksBriefing("Today's task summary"))
                return true
            }
            text.contains("open chat") || text.contains("show chat") || text.contains("chatbot") -> {
                _uiState.update { it.copy(activeLens = VoiceLens.CHAT) }
                speakAndDisplay("Opening touch and voice chat console.")
                return true
            }
        }

        if (text == "what time is it" || text == "time" || text == "current time") {
            val now = Calendar.getInstance()
            val formatted = String.format("%02d:%02d", now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))
            speakAndDisplay("The time is $formatted.")
            return true
        }

        if (text == "volume up" || text == "louder") {
            speakAndDisplay(deviceController.adjustVolume(15))
            return true
        }
        if (text == "volume down" || text == "quieter") {
            speakAndDisplay(deviceController.adjustVolume(-15))
            return true
        }
        if (text == "mute") {
            speakAndDisplay(deviceController.setVolumePercent(0))
            return true
        }

        // --- Real Android OS & Cross-App Control (via AccessibilityService) ---
        if (text == "enable voice control" || text == "accessibility settings" || text == "open accessibility") {
            speakAndDisplay(JavriesAccessibilityService.openAccessibilitySettings(context))
            return true
        }
        if (text == "go home" || text == "home screen" || text == "press home") {
            executeAction("GLOBAL_HOME", "", "", 0)
            return true
        }
        if (text == "go back" || text == "press back" || text == "navigate back") {
            executeAction("GLOBAL_BACK", "", "", 0)
            return true
        }
        if (text == "recent apps" || text == "recents" || text == "app switcher" || text == "show recent apps") {
            executeAction("GLOBAL_RECENTS", "", "", 0)
            return true
        }
        if (text == "open notifications" || text == "show notifications" || text == "pull down notifications") {
            executeAction("GLOBAL_NOTIFICATIONS", "", "", 0)
            return true
        }
        if (text == "quick settings" || text == "open quick settings" || text == "control center") {
            executeAction("GLOBAL_QUICK_SETTINGS", "", "", 0)
            return true
        }
        if (text == "power menu" || text == "open power menu") {
            executeAction("POWER_DIALOG", "", "", 0)
            return true
        }
        if (text.contains("take screenshot") || text.contains("take a screenshot") || text == "screenshot") {
            executeAction("TAKE_SCREENSHOT", "", "", 0)
            return true
        }
        if (text == "scroll down" || text == "swipe down" || text == "page down") {
            executeAction("SCROLL_DOWN", "", "", 0)
            return true
        }
        if (text == "scroll up" || text == "swipe up" || text == "page up") {
            executeAction("SCROLL_UP", "", "", 0)
            return true
        }
        if (text == "read screen" || text == "what's on screen" || text == "what is on screen" || text == "describe screen") {
            val svc = JavriesAccessibilityService.instance
            if (svc == null) {
                speakAndDisplay(JavriesAccessibilityService.openAccessibilitySettings(context))
            } else {
                speakAndDisplay(svc.readScreenSummary())
            }
            return true
        }
        if ((text.startsWith("tap ") || text.startsWith("click ")) &&
            !text.contains(" and ") && !text.contains(" then ")
        ) {
            val label = text.removePrefix("tap ").removePrefix("click ").trim()
            if (label.isNotEmpty() && !label.contains("orb")) {
                executeAction("CLICK_TEXT", label, "", 0)
                return true
            }
        }

        // --- Real Android Media Playback Controls ---
        when {
            text == "pause music" || text == "pause media" || text == "pause song" || text == "pause" -> {
                executeAction("MEDIA_CONTROL", "PAUSE", "", 0)
                return true
            }
            text == "play music" || text == "resume music" || text == "resume media" || text == "play song" -> {
                executeAction("MEDIA_CONTROL", "PLAY", "", 0)
                return true
            }
            text == "next song" || text == "next track" || text == "skip song" || text == "skip track" -> {
                executeAction("MEDIA_CONTROL", "NEXT", "", 0)
                return true
            }
            text == "previous song" || text == "previous track" || text == "last song" -> {
                executeAction("MEDIA_CONTROL", "PREVIOUS", "", 0)
                return true
            }
            text == "stop music" || text == "stop media" -> {
                executeAction("MEDIA_CONTROL", "STOP", "", 0)
                return true
            }
        }

        // --- Ringer Modes ---
        if (text == "silent mode" || text == "set silent" || text == "phone silent") {
            executeAction("RINGER_MODE", "SILENT", "", 0)
            return true
        }
        if (text == "vibrate mode" || text == "set vibrate" || text == "phone vibrate") {
            executeAction("RINGER_MODE", "VIBRATE", "", 0)
            return true
        }
        if (text == "normal mode" || text == "ring mode" || text == "sound normal") {
            executeAction("RINGER_MODE", "NORMAL", "", 0)
            return true
        }

        // --- Files, Downloads & Video Camera (Zero-Permission SAF / Intents) ---
        if (text == "open files" || text == "file manager" || text == "open file manager" || text == "browse files") {
            executeAction("OPEN_FILES", "", "", 0)
            return true
        }
        if (text == "open downloads" || text == "show downloads" || text == "downloads") {
            executeAction("OPEN_DOWNLOADS", "", "", 0)
            return true
        }
        if (text.contains("open video camera") || text.contains("record video") || text == "video camera") {
            executeAction("OPEN_VIDEO_CAMERA", "", "", 0)
            return true
        }

        // --- Installed App Management ---
        if (text == "list apps" || text == "installed apps" || text == "my apps") {
            val apps = deviceController.listInstalledApps(12)
            if (apps.isEmpty()) {
                speakAndDisplay("I could not read installed launcher apps on this device.")
            } else {
                speakAndDisplay("Installed apps include: ${apps.joinToString(", ")}.")
            }
            return true
        }
        if (text.startsWith("app info ") && !text.contains(" and ")) {
            val appName = text.removePrefix("app info ").trim()
            executeAction("OPEN_APP_INFO", appName, "", 0)
            return true
        }
        if (text.startsWith("uninstall ") && !text.contains(" and ")) {
            val appName = text.removePrefix("uninstall ").trim()
            val res = deviceController.uninstallApp(appName)
            speakAndDisplay(res.getOrElse { it.localizedMessage ?: "Could not uninstall $appName." })
            return true
        }

        // --- Direct Android Settings Panels ---
        val panelMap = mapOf(
            "open wifi" to "wifi",
            "wifi settings" to "wifi",
            "wi-fi settings" to "wifi",
            "open bluetooth" to "bluetooth",
            "bluetooth settings" to "bluetooth",
            "open mobile data" to "mobile_data",
            "data settings" to "mobile_data",
            "open hotspot" to "hotspot",
            "hotspot settings" to "hotspot",
            "airplane mode" to "airplane",
            "open battery settings" to "battery",
            "battery saver" to "battery",
            "sound settings" to "sound",
            "open sound settings" to "sound",
            "display settings" to "display",
            "open display settings" to "display",
            "storage settings" to "storage",
            "open storage settings" to "storage",
            "do not disturb" to "dnd",
            "open dnd" to "dnd",
            "developer options" to "developer",
            "apps settings" to "apps",
            "open apps settings" to "apps",
            "notification settings" to "notifications",
            "open location" to "location",
            "gps settings" to "location",
        )
        panelMap.entries.firstOrNull { text == it.key || text.contains(it.key) }?.let { (_, panel) ->
            executeAction("OPEN_PANEL", panel, "", 0)
            return true
        }

        // --- Instant Direct Single-App Launcher (when not chained into a multi-step command) ---
        if ((text.startsWith("open ") || text.startsWith("launch ")) &&
            !text.contains(" and ") && !text.contains(" then ") && !text.contains(",")
        ) {
            val appQuery = text.removePrefix("open ").removePrefix("launch ").trim()
            val reserved = listOf("chat", "memory", "smart home", "lab", "logs", "vision", "matrix", "catalogue", "catalog", "terminal", "files", "downloads")
            if (appQuery.isNotEmpty() && reserved.none { appQuery.contains(it) }) {
                val res = deviceController.openAppByName(appQuery)
                if (res.isSuccess) {
                    val msg = res.getOrThrow()
                    recordLog("DEVICE", msg, "OK")
                    speakAndDisplay(msg)
                    return true
                }
            }
        }

        return false
    }

    private suspend fun executeAction(
        action: String,
        target: String,
        extra: String,
        numberValue: Int,
    ) {
        when (action.uppercase()) {
            "FLASHLIGHT_ON" -> {
                val res = deviceController.setFlashlight(true)
                val msg = res.getOrElse { it.localizedMessage ?: "Flashlight unavailable." }
                recordLog("DEVICE", "Flashlight ON", if (res.isSuccess) "OK" else "ERROR")
                speakAndDisplay(msg)
            }
            "FLASHLIGHT_OFF" -> {
                val res = deviceController.setFlashlight(false)
                val msg = res.getOrElse { it.localizedMessage ?: "Flashlight unavailable." }
                recordLog("DEVICE", "Flashlight OFF", if (res.isSuccess) "OK" else "ERROR")
                speakAndDisplay(msg)
            }
            "VOLUME_SET" -> {
                val msg = deviceController.setVolumePercent(numberValue.takeIf { it > 0 } ?: 60)
                recordLog("DEVICE", msg, "OK")
            }
            "VOLUME_UP" -> deviceController.adjustVolume(15)
            "VOLUME_DOWN" -> deviceController.adjustVolume(-15)
            "BRIGHTNESS_SET" -> {
                val pct = numberValue.coerceIn(5, 100)
                deviceController.recordBrightnessPercent(pct)
                _uiState.update { it.copy(requestedBrightnessPercent = pct) }
                recordLog("DEVICE", "Brightness -> $pct%", "OK")
            }
            "OPEN_APP" -> {
                val res = deviceController.openAppByName(target)
                recordLog("DEVICE", "Open app: $target", if (res.isSuccess) "OK" else "ERROR")
                if (res.isFailure) {
                    speakAndDisplay(res.exceptionOrNull()?.localizedMessage ?: "App not found.")
                }
            }
            "OPEN_PANEL" -> {
                val msg = deviceController.openSystemPanel(target)
                recordLog("DEVICE", msg, "OK")
            }
            "SET_ALARM" -> {
                val parts = target.split(":")
                val h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 7
                val m = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
                val msg = deviceController.setAlarm(h, m, extra.ifBlank { "JAVRIES Alarm" })
                recordLog("DEVICE", msg, "OK")
            }
            "SET_TIMER" -> {
                val secs = numberValue.takeIf { it > 0 } ?: 60
                val msg = deviceController.setTimer(secs, extra.ifBlank { "JAVRIES Timer" })
                recordLog("DEVICE", msg, "OK")
            }
            "WEB_SEARCH" -> {
                deviceController.webSearch(target)
                recordLog("WEB", "Search: $target", "OK")
            }
            "OPEN_URL" -> {
                deviceController.openUrl(target)
                recordLog("WEB", "URL: $target", "OK")
            }
            "OPEN_MAPS" -> {
                deviceController.openMaps(target)
                recordLog("LOCATION", "Navigate: $target", "OK")
            }
            "DRAFT_SMS" -> {
                deviceController.draftSms(target, extra)
                recordLog("MSG", "SMS draft -> $target", "OK")
            }
            "DRAFT_EMAIL" -> {
                deviceController.draftEmail(target, "From JAVRIES", extra)
                recordLog("MSG", "Email draft -> $target", "OK")
            }
            "DIAL_NUMBER" -> {
                deviceController.dialNumber(target)
                recordLog("CALL", "Dial: $target", "OK")
            }
            "REMEMBER" -> {
                val k = target.ifBlank { "Memory" }
                val v = extra.ifBlank { target }
                repository.remember(k, v)
                if (isCloudSignedIn) cloudRepository.saveMemory(k, v)
                recordLog("MEMORY", "Saved: $k", "OK")
            }
            "SEARCH_MEMORY" -> {
                val hits = _uiState.value.memories.filter {
                    it.key.contains(target, true) || it.value.contains(target, true)
                }
                _uiState.update { it.copy(activeLens = VoiceLens.MEMORY) }
                if (hits.isEmpty()) {
                    speakAndDisplay("I found no memory matching $target.")
                } else {
                    speakAndDisplay("I found ${hits.size} entries. Top match: ${hits.first().key} is ${hits.first().value}.")
                }
            }
            "FORGET_MEMORY" -> {
                val matching = _uiState.value.memories.filter {
                    it.key.contains(target, true) || it.value.contains(target, true)
                }
                matching.forEach { m ->
                    if (isCloudSignedIn) {
                        memoryCloudIds[m.id]?.let { cloudId ->
                            cloudRepository.deleteMemory(cloudId)
                        }
                    }
                }
                val localCount = repository.forget(target)
                val total = maxOf(matching.size, localCount)
                recordLog("MEMORY", "Forgot $total entries matching $target", "OK")
                speakAndDisplay(if (total > 0) "Forgotten $total memory entries." else "Nothing matched $target.")
            }
            "ADD_TASK" -> {
                val t = target.ifBlank { extra }
                repository.addTask(t, "TASK")
                if (isCloudSignedIn) cloudRepository.addTask(t, "TASK")
                recordLog("TASK", "Added task: $t", "OK")
            }
            "ADD_NOTE" -> {
                val t = target.ifBlank { extra }
                repository.addTask(t, "NOTE")
                if (isCloudSignedIn) cloudRepository.addTask(t, "NOTE")
                recordLog("NOTE", "Saved note: $t", "OK")
            }
            "ADD_GOAL" -> {
                val t = target.ifBlank { extra }
                repository.addTask(t, "GOAL")
                if (isCloudSignedIn) cloudRepository.addTask(t, "GOAL")
                recordLog("GOAL", "Added goal: $t", "OK")
            }
            "ADD_HABIT" -> {
                val t = target.ifBlank { extra }
                repository.addTask(t, "HABIT")
                if (isCloudSignedIn) cloudRepository.addTask(t, "HABIT")
                recordLog("HABIT", "Added habit: $t", "OK")
            }
            "COMPLETE_TASK" -> {
                repository.completeTask(target)
                if (isCloudSignedIn) {
                    _uiState.value.tasks.firstOrNull { it.title.contains(target, true) }?.let { match ->
                        taskCloudIds[match.id]?.let { cid -> cloudRepository.updateTaskCompleted(cid, true) }
                    }
                }
                recordLog("TASK", "Completed: $target", "OK")
            }
            "IOT_ON", "IOT_OFF" -> {
                val turnOn = action.equals("IOT_ON", ignoreCase = true)
                val nodes = _uiState.value.iotNodes
                val match = when {
                    numberValue in 1..4 -> nodes.filter { it.channel == numberValue }
                    target.contains("all", ignoreCase = true) -> nodes.filter { it.channel in 1..4 }
                    else -> nodes.filter {
                        it.name.contains(target, ignoreCase = true) ||
                            it.type.equals(target, ignoreCase = true)
                    }
                }
                var confirmed = 0
                var failed = 0
                var localOnly = 0
                for (node in match) {
                    val res = deviceController.triggerIotRelay(node.endpointUrl, turnOn)
                    when (res.outcome) {
                        RelayOutcome.HARDWARE_CONFIRMED -> {
                            confirmed++
                            repository.setIotState(node.nodeId, turnOn)
                            if (isCloudSignedIn) {
                                cloudRepository.updateIotNodeActive(node.nodeId, turnOn)
                            }
                        }
                        RelayOutcome.LOCAL_ONLY_NO_HUB -> {
                            localOnly++
                            repository.setIotState(node.nodeId, turnOn)
                            if (isCloudSignedIn) {
                                cloudRepository.updateIotNodeActive(node.nodeId, turnOn)
                            }
                        }
                        RelayOutcome.FAILED -> failed++
                    }
                }
                _uiState.update { it.copy(activeLens = VoiceLens.IOT) }
                recordLog("IOT", "Voice relay $target -> ${if (turnOn) "ON" else "OFF"} ($confirmed ok, $localOnly local, $failed failed)", if (failed > 0) "ERROR" else "OK")
                if (failed > 0) {
                    speakAndDisplay("$failed relay command${if (failed == 1) "" else "s"} failed to confirm with hardware.")
                }
            }
            "OPEN_LENS" -> {
                val lens = runCatching { VoiceLens.valueOf(target.uppercase()) }.getOrDefault(VoiceLens.NONE)
                _uiState.update { it.copy(activeLens = lens) }
            }
            "CLOSE_LENS" -> dismissLens()
            "OPEN_VISION_PICKER" -> triggerVisionPicker()
            "SWITCH_LANGUAGE" -> {
                _uiState.update { it.copy(language = "EN") }
                voiceEngine.setLanguage("EN")
            }
            "SET_OFFLINE_MODE" -> {
                val enable = extra.equals("ON", true) || target.equals("ON", true)
                _uiState.update {
                    it.copy(
                        offlineMode = enable,
                        orbState = if (enable) OrbState.OFFLINE else OrbState.IDLE,
                    )
                }
            }
            "READ_STATUS" -> {
                val snap = deviceController.refreshTelemetry()
                _uiState.update { it.copy(activeLens = VoiceLens.STATUS, telemetry = snap) }
            }
            "SCHEDULE_BRIEFING" -> {
                val parts = target.split(":")
                val h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 8
                val m = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
                val lbl = extra.ifBlank { "Daily Task Briefing" }
                scheduleDailyBriefing(lbl, h, m, repeatDaily = true)
            }
            "CALL_ME_BRIEFING" -> {
                triggerIncomingBriefing(extra.ifBlank { "Daily Task Briefing" })
            }
            "READ_TASKS" -> {
                _uiState.update { it.copy(activeLens = VoiceLens.MEMORY) }
                speakAndDisplay(buildTodayTasksBriefing("Today's task summary"))
            }
            "CONNECT_HUB" -> {
                if (target.isNotBlank()) {
                    setHubBaseUrl(target)
                } else {
                    probeHubNow()
                }
                _uiState.update { it.copy(activeLens = VoiceLens.IOT) }
            }
            "LOCK_VAULT" -> {
                lockVault()
            }
            "OPEN_CHAT" -> {
                _uiState.update { it.copy(activeLens = VoiceLens.CHAT) }
            }
            "EMERGENCY_STOP" -> {
                voiceEngine.stopSpeaking()
                _uiState.update { it.copy(activeLens = VoiceLens.NONE, pendingConfirmation = null) }
            }
            "GLOBAL_HOME" -> runAccessibilityAction("Home screen") { it.goHome() }
            "GLOBAL_BACK" -> runAccessibilityAction("Back") { it.goBack() }
            "GLOBAL_RECENTS" -> runAccessibilityAction("Recent apps") { it.openRecents() }
            "GLOBAL_NOTIFICATIONS" -> runAccessibilityAction("Notifications") { it.openNotifications() }
            "GLOBAL_QUICK_SETTINGS" -> runAccessibilityAction("Quick settings") { it.openQuickSettings() }
            "POWER_DIALOG" -> runAccessibilityAction("Power menu") { it.openPowerDialog() }
            "TAKE_SCREENSHOT" -> runAccessibilityAction("Screenshot") { it.takeScreenshot() }
            "LOCK_SCREEN" -> {
                val svc = JavriesAccessibilityService.instance
                if (svc != null && svc.lockScreen()) {
                    recordLog("DEVICE", "Screen locked via Accessibility", "OK")
                    speakAndDisplay("Screen locked.")
                } else {
                    lockVault()
                    speakAndDisplay(JavriesAccessibilityService.openAccessibilitySettings(context))
                }
            }
            "SCROLL_DOWN" -> runAccessibilityAction("Scroll down") { it.scrollScreen(forward = true) }
            "SCROLL_UP" -> runAccessibilityAction("Scroll up") { it.scrollScreen(forward = false) }
            "CLICK_TEXT" -> {
                val svc = JavriesAccessibilityService.instance
                if (svc == null) {
                    speakAndDisplay(JavriesAccessibilityService.openAccessibilitySettings(context))
                } else {
                    val res = svc.clickByText(target)
                    val msg = res.getOrElse { it.localizedMessage ?: "Could not find $target on screen." }
                    recordLog("ACCESSIBILITY", msg, if (res.isSuccess) "OK" else "ERROR")
                    speakAndDisplay(msg)
                }
            }
            "MEDIA_CONTROL" -> {
                val msg = deviceController.controlMedia(target.ifBlank { extra })
                recordLog("MEDIA", msg, "OK")
                speakAndDisplay(msg)
            }
            "RINGER_MODE" -> {
                val msg = deviceController.setRingerMode(target.ifBlank { extra })
                recordLog("DEVICE", msg, "OK")
                speakAndDisplay(msg)
            }
            "OPEN_FILES" -> {
                val msg = deviceController.openFiles()
                recordLog("FILES", msg, "OK")
                speakAndDisplay(msg)
            }
            "OPEN_DOWNLOADS" -> {
                val msg = deviceController.openDownloads()
                recordLog("FILES", msg, "OK")
                speakAndDisplay(msg)
            }
            "OPEN_APP_INFO" -> {
                val res = deviceController.openAppInfo(target)
                val msg = res.getOrElse { it.localizedMessage ?: "Could not open app info." }
                recordLog("DEVICE", msg, if (res.isSuccess) "OK" else "ERROR")
                speakAndDisplay(msg)
            }
            "OPEN_VIDEO_CAMERA" -> {
                val msg = deviceController.openCameraMode(video = true)
                recordLog("CAMERA", msg, "OK")
                speakAndDisplay(msg)
            }
        }
    }

    private suspend fun runAccessibilityAction(
        label: String,
        block: (JavriesAccessibilityService) -> Boolean,
    ) {
        val svc = JavriesAccessibilityService.instance
        if (svc == null) {
            recordLog("ACCESSIBILITY", "Prompted user to enable for: $label", "PENDING")
            speakAndDisplay(JavriesAccessibilityService.openAccessibilitySettings(context))
            return
        }
        val ok = block(svc)
        recordLog("ACCESSIBILITY", "$label -> ${if (ok) "OK" else "FAILED"}", if (ok) "OK" else "ERROR")
        speakAndDisplay(if (ok) "$label done." else "$label is unavailable on this screen or Android version.")
    }

    private suspend fun runAgentPlan(plan: AgentPlan) {
        val logLines = mutableListOf(ensureHiBoss(plan.goalSummary))
        _uiState.update {
            it.copy(
                activeLens = VoiceLens.CHAT,
                orbState = OrbState.THINKING,
                streamingReply = logLines.joinToString("\n"),
            )
        }
        recordLog("ULTRON", "Starting plan (${plan.steps.size} steps): ${plan.goalSummary}", "OK")

        for (step in plan.steps) {
            val label = step.description.ifBlank { step.action.replace("_", " ").lowercase() }
            try {
                executeAction(step.action, step.target, step.extra, step.numberValue)
                logLines.add("• $label — DONE")
                recordLog("ULTRON", "Step OK: $label", "OK")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val err = e.localizedMessage ?: "failed"
                logLines.add("• $label — FAILED ($err)")
                recordLog("ULTRON", "Step FAILED: $label ($err)", "ERROR")
            }
            _uiState.update { it.copy(streamingReply = logLines.joinToString("\n")) }
            delay(180L)
        }

        // Append live telemetry snapshot when running diagnostic protocol
        if (plan.steps.any { it.action == "READ_STATUS" }) {
            val snap = deviceController.refreshTelemetry()
            logLines.add("")
            logLines.add(
                "Telemetry: Battery ${snap.batteryPercent}% (${String.format(Locale.US, "%.1f", snap.batteryTempC)}°C) • RAM ${snap.ramUsedPercent}% • Storage ${snap.storageFreeGb} GB free • Network ${snap.networkStatus} • Hub ${_uiState.value.hubStatus}"
            )
        }

        val locked = plan.steps.any { it.action == "LOCK_VAULT" }
        val finalReport = logLines.joinToString("\n")
        _uiState.update {
            it.copy(
                activeLens = if (locked) VoiceLens.NONE else VoiceLens.CHAT,
                streamingReply = "",
                lastJavriesReply = finalReport,
                orbState = if (it.offlineMode || !it.telemetry.isConnected) OrbState.OFFLINE else OrbState.IDLE,
            )
        }
        repository.recordMessage("JAVRIES", finalReport, "EN")
        if (isCloudSignedIn) {
            cloudRepository.recordMessage("JAVRIES", finalReport, "EN")
        }
        if (_uiState.value.voiceRepliesEnabled && !locked) {
            val doneCount = logLines.count { it.endsWith("— DONE") }
            val cleanGoal = plan.goalSummary.removePrefix("HI BOSS — ").removePrefix("HI BOSS").trim()
            voiceEngine.speak("HI BOSS, $cleanGoal $doneCount of ${plan.steps.size} steps completed.", "EN")
        }
    }

    private suspend fun recordLog(module: String, action: String, status: String) {
        repository.log(module, action, status)
        if (isCloudSignedIn) {
            cloudRepository.logActivity(module, action, status)
        }
    }

    private fun speakAndDisplay(reply: String, @Suppress("UNUSED_PARAMETER") language: String = "EN") {
        val prefixed = ensureHiBoss(reply)
        _uiState.update { it.copy(lastJavriesReply = prefixed) }
        viewModelScope.launch {
            repository.recordMessage("JAVRIES", prefixed, "EN")
            if (isCloudSignedIn) {
                cloudRepository.recordMessage("JAVRIES", prefixed, "EN")
            }
        }
        if (_uiState.value.voiceRepliesEnabled) {
            voiceEngine.speak(prefixed, "EN")
        }
    }

    fun onAppBackground() {
        deviceController.stopSensors()
        voiceEngine.pause()
    }

    fun onAppForeground() {
        deviceController.startSensors()
        voiceEngine.resume(_uiState.value.hasMicPermission)
    }

    override fun onCleared() {
        super.onCleared()
        deviceController.stopSensors()
        voiceEngine.release()
    }
}

private data class Tuple6<A, B, C, D, E, F>(
    val a: A,
    val b: B,
    val c: C,
    val d: D,
    val e: E,
    val f: F,
)
