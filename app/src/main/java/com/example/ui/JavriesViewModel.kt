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
import com.example.device.DeviceController
import com.example.reminder.ReminderScheduler
import com.example.voice.VoiceEngine
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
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

    private val _uiState = MutableStateFlow(JavriesUiState(userEmail = userEmail))
    val uiState: StateFlow<JavriesUiState> = _uiState.asStateFlow()

    private var hasGreeted = false
    private val memoryCloudIds = mutableMapOf<Long, String>()
    private val taskCloudIds = mutableMapOf<Long, String>()
    private val scheduleCloudIds = mutableMapOf<Long, String>()
    private var lastSensorEnvReading: String = ""
    private var lastSensorDoorReading: String = ""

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
            cloudRepository.seedDefaultIotNodesIfMissing()
            cloudRepository.logActivity("CORE", "JAVRIES session started", "OK")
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
        observeCloudStreams()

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
                _uiState.update { state ->
                    val offline = state.offlineMode || !snap.isConnected
                    val orb = if (offline && state.orbState == OrbState.IDLE) OrbState.OFFLINE else state.orbState
                    state.copy(telemetry = snap, orbState = orb)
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
                // Play the user's real deep voice intro ("Hi, I am Javries.") first
                voiceEngine.playRawClip(R.raw.javries_intro) {
                    voiceEngine.speak(greeting, _uiState.value.language)
                }
            }
        }
    }

    private fun observeCloudStreams() {
        viewModelScope.launch {
            cloudRepository.observeMemories(currentUserId)
                .catch { error -> handleStreamError("memories", error) }
                .collect { items ->
                    memoryCloudIds.clear()
                    val mapped = items.mapIndexed { idx, item ->
                        val syntheticId = idx.toLong() + 1L
                        memoryCloudIds[syntheticId] = item.id
                        MemoryEntry(
                            id = syntheticId,
                            key = item.key,
                            value = item.value,
                            category = item.category,
                            timestamp = item.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                        )
                    }
                    _uiState.update { it.copy(memories = mapped, cloudSyncLabel = "CLOUD SYNC") }
                }
        }

        viewModelScope.launch {
            cloudRepository.observeTasks(currentUserId)
                .catch { error -> handleStreamError("tasks", error) }
                .collect { items ->
                    taskCloudIds.clear()
                    val mapped = items.mapIndexed { idx, item ->
                        val syntheticId = idx.toLong() + 1L
                        taskCloudIds[syntheticId] = item.id
                        TaskEntry(
                            id = syntheticId,
                            title = item.title,
                            type = item.type,
                            isCompleted = item.completed,
                            timestamp = item.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                        )
                    }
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
                    scheduleCloudIds.clear()
                    val mapped = items.mapIndexed { idx, item ->
                        val syntheticId = idx.toLong() + 1L
                        scheduleCloudIds[syntheticId] = item.id
                        val entry = ReminderScheduleEntry(
                            id = syntheticId,
                            label = item.label,
                            hour = item.hour.toInt(),
                            minute = item.minute.toInt(),
                            repeatDaily = item.repeatDaily,
                            enabled = item.enabled,
                            timestamp = item.updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
                        )
                        val reqId = item.id.hashCode()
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

    private fun buildBootGreeting(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val salutation = when {
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            else -> "Good evening"
        }
        val telemetry = deviceController.refreshTelemetry()
        return "$salutation. Systems online and synced to your secure cloud. Power core at ${telemetry.batteryPercent} percent. Awaiting your command, sir."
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
                cloudRepository.updateIotNodeEndpointAndReading(nodeId, endpointUrl = endpoint)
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
            cloudRepository.updateIotNodeEndpointAndReading("sensor_env", reading = result.tempReading)
        }
        if (!result.doorReading.isNullOrBlank() && result.doorReading != lastSensorDoorReading) {
            lastSensorDoorReading = result.doorReading
            repository.setIotReading("sensor_door", result.doorReading)
            cloudRepository.updateIotNodeEndpointAndReading("sensor_door", reading = result.doorReading)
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
            relays.forEach { node ->
                repository.setIotState(node.nodeId, turnOn)
                cloudRepository.updateIotNodeActive(node.nodeId, turnOn)
                deviceController.triggerIotRelay(node.endpointUrl, turnOn)
            }
            recordLog("IOT", "ALL RELAYS -> ${if (turnOn) "ON" else "OFF"}", "OK")
            speakAndDisplay("All smart home relays switched ${if (turnOn) "on" else "off"}.")
        }
    }

    fun scheduleDailyBriefing(label: String, hour: Int, minute: Int, repeatDaily: Boolean = true) {
        val cleanLabel = label.trim().ifBlank { "Daily Task Briefing" }
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        viewModelScope.launch {
            val localId = repository.addSchedule(cleanLabel, h, m, repeatDaily)
            cloudRepository.addSchedule(cleanLabel, h, m, repeatDaily)
            ReminderScheduler.scheduleBriefing(
                context = context,
                requestId = localId.toInt(),
                label = cleanLabel,
                hour = h,
                minute = m,
                repeatDaily = repeatDaily,
            )
            val timeStr = String.format("%02d:%02d", h, m)
            recordLog("TASK", "Scheduled call briefing '$cleanLabel' at $timeStr", "OK")
            speakAndDisplay("Briefing call '$cleanLabel' scheduled for $timeStr.")
        }
    }

    fun toggleSchedule(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            val cloudId = scheduleCloudIds[id]
            val item = _uiState.value.schedules.firstOrNull { it.id == id }
            if (!cloudId.isNullOrBlank()) {
                cloudRepository.updateScheduleEnabled(cloudId, enabled)
            } else {
                repository.toggleSchedule(id, enabled)
            }
            if (item != null) {
                val reqId = (cloudId ?: id.toString()).hashCode()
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
            val reqId = (cloudId ?: id.toString()).hashCode()
            ReminderScheduler.cancelBriefing(context, reqId)
            if (!cloudId.isNullOrBlank()) {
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
            cloudRepository.recordMessage("JAVRIES", briefingText, _uiState.value.language)
        }
        voiceEngine.playRawClip(R.raw.javries_intro) {
            voiceEngine.speak(briefingText, _uiState.value.language)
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
            if (!cloudId.isNullOrBlank()) {
                cloudRepository.updateTaskCompleted(cloudId, done)
            } else {
                repository.toggleTask(id, done)
            }
        }
    }

    fun deleteMemoryById(id: Long) {
        viewModelScope.launch {
            val cloudId = memoryCloudIds[id]
            if (!cloudId.isNullOrBlank()) {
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
            repository.setIotState(nodeId, turnOn)
            cloudRepository.updateIotNodeActive(nodeId, turnOn)
            val result = deviceController.triggerIotRelay(node.endpointUrl, turnOn)
            val note = result.getOrElse { it.localizedMessage ?: "Hardware unreachable." }
            recordLog("IOT", "${node.name} -> ${if (turnOn) "ON" else "OFF"}", if (result.isSuccess) "OK" else "ERROR")
            speakAndDisplay("${node.name} switched ${if (turnOn) "on" else "off"}. $note")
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
                    lower.contains("okay") || lower.contains("ok") || lower.contains("ஆம்") || lower.contains("சரி") -> {
                    _uiState.update { it.copy(pendingConfirmation = null) }
                    viewModelScope.launch {
                        executeAction(pending.action, pending.target, pending.extra, 0)
                    }
                    return
                }
                lower.contains("no") || lower.contains("cancel") || lower.contains("stop") ||
                    lower.contains("வேண்டாம்") || lower.contains("இல்லை") -> {
                    _uiState.update { it.copy(pendingConfirmation = null) }
                    speakAndDisplay("Cancelled.")
                    return
                }
            }
        }

        viewModelScope.launch {
            repository.recordMessage("USER", cleaned, _uiState.value.language)
            cloudRepository.recordMessage("USER", cleaned, _uiState.value.language)

            val localHandled = tryLocalCommand(cleaned)
            if (localHandled) return@launch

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

            val decisionResult = aiService.processCommand(
                utterance = cleaned,
                preferredLanguage = _uiState.value.language,
                contextSummary = contextSummary,
            )

            decisionResult.onSuccess { decision ->
                handleAiDecision(decision)
            }.onFailure { err ->
                val message = err.localizedMessage ?: "Unable to reach AI core."
                _uiState.update {
                    it.copy(
                        orbState = OrbState.ERROR,
                        errorDetail = message,
                        statusBanner = message,
                        lastJavriesReply = "AI core error: $message",
                    )
                }
                recordLog("AI", "Inference error: $message", "ERROR")
                voiceEngine.speak("Connection issue with the AI brain. $message", _uiState.value.language)
            }
        }
    }

    private suspend fun handleAiDecision(decision: JavriesAiDecision) {
        if (decision.language == "TA" || decision.language == "EN") {
            _uiState.update { it.copy(language = decision.language) }
            voiceEngine.setLanguage(decision.language)
        }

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
            speakAndDisplay(prompt, decision.language)
            return
        }

        speakAndDisplay(decision.reply, decision.language)
        if (decision.action != "NONE") {
            executeAction(decision.action, decision.target, decision.extra, decision.numberValue)
        }
    }

    private suspend fun tryLocalCommand(raw: String): Boolean {
        val text = raw.lowercase()
            .replace("hey javries", "")
            .replace("javries", "")
            .replace("jarvis", "")
            .replace("ஜார்விஸ்", "")
            .trim()

        if (text.isEmpty()) {
            speakAndDisplay(if (_uiState.value.language == "TA") "சொல்லுங்கள், நான் கேட்கிறேன்." else "Yes, I am listening.")
            return true
        }

        if (text == "sign out" || text == "log out" || text == "logout") {
            speakAndDisplay("Signing out securely.")
            delay(800L)
            _uiState.update { it.copy(signOutTick = it.signOutTick + 1) }
            return true
        }

        // Play uploaded voice intros on demand
        if (text.contains("full intro") || text.contains("doom intro") ||
            text.contains("doom voice intro") || text.contains("manifesto")
        ) {
            _uiState.update {
                it.copy(
                    lastJavriesReply = "Playing full JAVRIES commanding voice introduction. Systems online, awaiting your command, sir."
                )
            }
            voiceEngine.playRawClip(R.raw.javries_voice_manifesto)
            return true
        }
        if (text.contains("introduce yourself") || text.contains("play intro") ||
            text == "who are you"
        ) {
            val introText = "Hi, I am Javries. Built to think, analyze, remember, and solve problems with precision. Awaiting your command, sir."
            _uiState.update { it.copy(lastJavriesReply = introText) }
            voiceEngine.playRawClip(R.raw.javries_intro) {
                voiceEngine.speak(
                    "Built to think, analyze, remember, and solve problems with precision. Awaiting your command, sir.",
                    _uiState.value.language,
                )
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

        if (text.contains("tamil") && (text.contains("speak") || text.contains("switch") || text.contains("mode")) ||
            text.contains("தமிழில்")
        ) {
            _uiState.update { it.copy(language = "TA") }
            voiceEngine.setLanguage("TA")
            speakAndDisplay("சரி, இனி நான் தமிழில் பேசுகிறேன்.", "TA")
            return true
        }
        if (text.contains("english") && (text.contains("speak") || text.contains("switch") || text.contains("mode"))) {
            _uiState.update { it.copy(language = "EN") }
            voiceEngine.setLanguage("EN")
            speakAndDisplay("Switched to English voice mode.", "EN")
            return true
        }

        if ((text.contains("flashlight") || text.contains("torch") || text.contains("டார்ச்")) &&
            (text.contains("on") || text.contains("start") || text.contains("ஆன்"))
        ) {
            executeAction("FLASHLIGHT_ON", "", "", 0)
            return true
        }
        if ((text.contains("flashlight") || text.contains("torch") || text.contains("டார்ச்")) &&
            (text.contains("off") || text.contains("stop") || text.contains("ஆஃப்"))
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

        when {
            text.contains("catalogue") || text.contains("catalog") || text.contains("all features") ||
                text.contains("208") || text.contains("feature list") -> {
                _uiState.update { it.copy(activeLens = VoiceLens.CATALOG) }
                speakAndDisplay("Opening the A to Z master catalogue. Twenty-six categories and two hundred eight modules are ready.")
                return true
            }
            text.contains("show memory") || text.contains("open memory") || text.contains("memory vault") ||
                text.contains("show notes") || text.contains("show tasks") -> {
                _uiState.update { it.copy(activeLens = VoiceLens.MEMORY) }
                speakAndDisplay("Displaying your synced memory vault and active tasks.")
                return true
            }
            text.contains("smart home") || text.contains("relay") || text.contains("iot") ||
                text.contains("robotics") -> {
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
                speakAndDisplay(
                    "Battery at ${snap.batteryPercent} percent, RAM usage ${snap.ramUsedPercent} percent, " +
                        "storage free ${snap.storageFreeGb} gigabytes, network ${snap.networkStatus}."
                )
                return true
            }
            text.contains("lock session") || text.contains("session lock") ||
                text.contains("lock vault") || text.contains("lock javries") ||
                text.contains("lock phone") || text.contains("lock screen") -> {
                lockVault()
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

        if (text == "what time is it" || text == "time" || text == "current time" || text.contains("நேரம்")) {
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
                cloudRepository.saveMemory(k, v)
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
                    memoryCloudIds[m.id]?.let { cloudId ->
                        cloudRepository.deleteMemory(cloudId)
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
                cloudRepository.addTask(t, "TASK")
                recordLog("TASK", "Added task: $t", "OK")
            }
            "ADD_NOTE" -> {
                val t = target.ifBlank { extra }
                repository.addTask(t, "NOTE")
                cloudRepository.addTask(t, "NOTE")
                recordLog("NOTE", "Saved note: $t", "OK")
            }
            "ADD_GOAL" -> {
                val t = target.ifBlank { extra }
                repository.addTask(t, "GOAL")
                cloudRepository.addTask(t, "GOAL")
                recordLog("GOAL", "Added goal: $t", "OK")
            }
            "ADD_HABIT" -> {
                val t = target.ifBlank { extra }
                repository.addTask(t, "HABIT")
                cloudRepository.addTask(t, "HABIT")
                recordLog("HABIT", "Added habit: $t", "OK")
            }
            "COMPLETE_TASK" -> {
                repository.completeTask(target)
                _uiState.value.tasks.firstOrNull { it.title.contains(target, true) }?.let { match ->
                    taskCloudIds[match.id]?.let { cid -> cloudRepository.updateTaskCompleted(cid, true) }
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
                match.forEach { node ->
                    repository.setIotState(node.nodeId, turnOn)
                    cloudRepository.updateIotNodeActive(node.nodeId, turnOn)
                    deviceController.triggerIotRelay(node.endpointUrl, turnOn)
                }
                _uiState.update { it.copy(activeLens = VoiceLens.IOT) }
                recordLog("IOT", "Relay $target -> ${if (turnOn) "ON" else "OFF"}", "OK")
            }
            "OPEN_LENS" -> {
                val lens = runCatching { VoiceLens.valueOf(target.uppercase()) }.getOrDefault(VoiceLens.NONE)
                _uiState.update { it.copy(activeLens = lens) }
            }
            "CLOSE_LENS" -> dismissLens()
            "OPEN_VISION_PICKER" -> triggerVisionPicker()
            "SWITCH_LANGUAGE" -> {
                val lang = if (target.equals("TA", true) || target.contains("tamil", true)) "TA" else "EN"
                _uiState.update { it.copy(language = lang) }
                voiceEngine.setLanguage(lang)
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
        }
    }

    private suspend fun recordLog(module: String, action: String, status: String) {
        repository.log(module, action, status)
        cloudRepository.logActivity(module, action, status)
    }

    private fun speakAndDisplay(reply: String, language: String = _uiState.value.language) {
        _uiState.update { it.copy(lastJavriesReply = reply) }
        viewModelScope.launch {
            repository.recordMessage("JAVRIES", reply, language)
            cloudRepository.recordMessage("JAVRIES", reply, language)
        }
        voiceEngine.speak(reply, language)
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
