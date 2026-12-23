package com.example.ui

import android.graphics.Bitmap
import com.example.data.local.ActivityLogEntry
import com.example.data.local.ConversationEntry
import com.example.data.local.IotNodeEntry
import com.example.data.local.MemoryEntry
import com.example.data.local.ReminderScheduleEntry
import com.example.data.local.TaskEntry
import com.example.device.DeviceTelemetry

enum class OrbState(val label: String) {
    BOOTING("INITIALIZING"),
    IDLE("SYSTEM ONLINE"),
    LISTENING("LISTENING"),
    THINKING("THINKING"),
    SPEAKING("SPEAKING"),
    OFFLINE("OFFLINE CORE"),
    ALERT("CONFIRM ACTION"),
    ERROR("CORE NOTICE"),
}

enum class VoiceLens {
    NONE,
    CATALOG,
    MEMORY,
    STATUS,
    IOT,
    VISION,
    LOGS,
    CHAT,
}

data class PendingConfirmation(
    val prompt: String,
    val action: String,
    val target: String,
    val extra: String = "",
)

data class JavriesUiState(
    val orbState: OrbState = OrbState.IDLE,
    val activeLens: VoiceLens = VoiceLens.NONE,
    val language: String = "EN", // English-only
    val continuousListening: Boolean = true,
    val voiceRepliesEnabled: Boolean = true,
    val offlineMode: Boolean = false,
    val hasMicPermission: Boolean = false,
    val lastUserTranscript: String = "",
    val lastJavriesReply: String = "HI BOSS — Systems online. Ask me anything.",
    val partialTranscript: String = "",
    val audioAmplitude: Float = 0f,
    val statusBanner: String = "",
    val errorDetail: String = "",
    val telemetry: DeviceTelemetry = DeviceTelemetry(),
    val memories: List<MemoryEntry> = emptyList(),
    val conversations: List<ConversationEntry> = emptyList(),
    val tasks: List<TaskEntry> = emptyList(),
    val logs: List<ActivityLogEntry> = emptyList(),
    val iotNodes: List<IotNodeEntry> = emptyList(),
    val schedules: List<ReminderScheduleEntry> = emptyList(),
    val hubBaseUrl: String = "",
    val hubStatus: String = "NOT CONFIGURED", // CONNECTED, SEARCHING, OFFLINE, NOT CONFIGURED
    val incomingBriefingLabel: String? = null,
    val requestDeviceUnlockTick: Int = 0,
    val chatInputText: String = "",
    val chatMode: String = "CHAT", // "CHAT" or "CODE"
    val streamingReply: String = "",
    val catalogFilterLetter: String = "ALL",
    val pendingConfirmation: PendingConfirmation? = null,
    val visionPreviewBitmap: Bitmap? = null,
    val visionSummary: String = "",
    val visionBusy: Boolean = false,
    val requestedBrightnessPercent: Int? = null,
    val openVisionPickerTick: Int = 0,
    val modelTierLabel: String = "HYBRID",
    val isSessionLocked: Boolean = false,
    val cloudSyncLabel: String = "CLOUD SYNC",
    val userEmail: String = "",
    val signOutTick: Int = 0,
)
