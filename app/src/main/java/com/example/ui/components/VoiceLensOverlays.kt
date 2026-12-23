package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agent.PredictiveEngine
import com.example.data.catalog.CapabilityStatus
import com.example.data.catalog.IronManCapabilities
import com.example.ui.JavriesUiState
import com.example.ui.VoiceLens
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldHairline
import com.example.ui.theme.EmeraldNeon
import com.example.ui.theme.EmeraldSubtleBorder
import com.example.ui.theme.ForestElevated
import com.example.ui.theme.ForestPanelSolid
import com.example.ui.theme.HudAmberAlert
import com.example.ui.theme.HudCoralError
import com.example.ui.theme.HudOfflineTeal
import com.example.ui.theme.HudTextMuted
import com.example.ui.theme.HudTextPrimary
import com.example.ui.theme.HudTextSecondary
import com.example.ui.theme.VoidBlack
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun VoiceLensOverlay(
    state: JavriesUiState,
    onDismiss: () -> Unit,
    onToggleTask: (Long, Boolean) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onToggleIot: (String, Boolean) -> Unit,
    onToggleAllRelays: (Boolean) -> Unit,
    onSaveHubUrl: (String) -> Unit,
    onProbeHubNow: () -> Unit,
    onAddSchedule: (String, Int, Int, Boolean) -> Unit,
    onToggleSchedule: (Long, Boolean) -> Unit,
    onDeleteSchedule: (Long) -> Unit,
    onCallMeNow: () -> Unit,
    onQuickChatCommand: (String) -> Unit,
    onOpenVisionPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible = state.activeLens != VoiceLens.NONE
    if (visible) {
        BackHandler(onBack = onDismiss)
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it / 6 },
        exit = fadeOut() + slideOutVertically { it / 6 },
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(VoidBlack.copy(alpha = 0.84f))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ForestPanelSolid.copy(alpha = 0.96f))
                    .border(1.dp, EmeraldHairline, RoundedCornerShape(10.dp))
                    .clickable(enabled = false) {}
                    .padding(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when (state.activeLens) {
                                VoiceLens.CATALOG -> "J.A.R.V.I.S. 71-FEATURE MATRIX"
                                VoiceLens.MEMORY -> "TASKS, CALLS & MEMORY"
                                VoiceLens.STATUS -> "SUIT DIAGNOSTICS & TELEMETRY"
                                VoiceLens.IOT -> "SMART HOME AUTO-CONNECT"
                                VoiceLens.VISION -> "VISION & CAMERA SCANNER"
                                VoiceLens.LOGS -> "SECURITY & ACTIVITY LOG"
                                VoiceLens.CHAT -> "VOICE & TOUCH CHATBOT"
                                VoiceLens.NONE -> ""
                            },
                            style = MaterialTheme.typography.headlineSmall.copy(
                                color = EmeraldNeon,
                                fontSize = 14.sp,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Say \"Close\" or tap ORB below to return",
                            style = MaterialTheme.typography.labelSmall.copy(color = HudTextMuted),
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_lens_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close overlay",
                            tint = EmeraldBright,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = EmeraldSubtleBorder)
                Spacer(modifier = Modifier.height(10.dp))

                when (state.activeLens) {
                    VoiceLens.CATALOG -> CatalogLensContent(onQuickChatCommand = onQuickChatCommand)
                    VoiceLens.MEMORY -> MemoryLensContent(
                        state = state,
                        onToggleTask = onToggleTask,
                        onDeleteMemory = onDeleteMemory,
                        onAddSchedule = onAddSchedule,
                        onToggleSchedule = onToggleSchedule,
                        onDeleteSchedule = onDeleteSchedule,
                        onCallMeNow = onCallMeNow,
                    )
                    VoiceLens.STATUS -> StatusLensContent(state)
                    VoiceLens.IOT -> IotLensContent(
                        state = state,
                        onToggleIot = onToggleIot,
                        onToggleAllRelays = onToggleAllRelays,
                        onSaveHubUrl = onSaveHubUrl,
                        onProbeHubNow = onProbeHubNow,
                    )
                    VoiceLens.VISION -> VisionLensContent(state, onOpenVisionPicker)
                    VoiceLens.LOGS -> LogsLensContent(state)
                    VoiceLens.CHAT -> ChatLensContent(state, onQuickChatCommand)
                    VoiceLens.NONE -> Unit
                }
            }
        }
    }
}

@Composable
private fun CatalogLensContent(onQuickChatCommand: (String) -> Unit) {
    val allItems = remember { IronManCapabilities.domains.flatMap { it.items } }
    val liveCount = remember { allItems.count { it.status == CapabilityStatus.LIVE } }
    val localCount = remember { allItems.count { it.status == CapabilityStatus.LOCAL } }
    val bridgeCount = remember { allItems.count { it.status == CapabilityStatus.BRIDGE } }
    val hudCount = remember { allItems.count { it.status == CapabilityStatus.SIMULATED_HUD } }

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = "${IronManCapabilities.domains.size} DOMAINS  •  ${IronManCapabilities.totalCount} CAPABILITIES  •  TAP ANY TO RUN",
            style = MaterialTheme.typography.labelMedium.copy(color = EmeraldBright),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "$liveCount LIVE  •  $localCount LOCAL  •  $bridgeCount BRIDGE  •  $hudCount HUD TELEMETRY",
            style = MaterialTheme.typography.labelSmall.copy(color = HudTextMuted, fontSize = 10.sp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            items(IronManCapabilities.domains, key = { it.id }) { domain ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ForestElevated.copy(alpha = 0.65f))
                        .border(0.6.dp, EmeraldSubtleBorder, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                ) {
                    Text(
                        text = "${domain.id}. ${domain.title.uppercase(Locale.getDefault())}",
                        style = MaterialTheme.typography.labelLarge.copy(
                            color = EmeraldNeon,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    domain.items.forEach { item ->
                        val badgeColor = when (item.status) {
                            CapabilityStatus.LIVE -> EmeraldNeon
                            CapabilityStatus.LOCAL -> HudOfflineTeal
                            CapabilityStatus.BRIDGE -> HudAmberAlert
                            CapabilityStatus.SIMULATED_HUD -> HudTextSecondary
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onQuickChatCommand(item.sampleCommand) }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${item.number}. ${item.title}",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        color = HudTextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                                Text(
                                    text = "Say: \"${item.sampleCommand}\"",
                                    style = MaterialTheme.typography.labelSmall.copy(color = HudTextMuted),
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(badgeColor.copy(alpha = 0.14f))
                                    .border(0.6.dp, badgeColor.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = item.status.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = badgeColor,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryLensContent(
    state: JavriesUiState,
    onToggleTask: (Long, Boolean) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onAddSchedule: (String, Int, Int, Boolean) -> Unit,
    onToggleSchedule: (Long, Boolean) -> Unit,
    onDeleteSchedule: (Long) -> Unit,
    onCallMeNow: () -> Unit,
) {
    var scheduleLabel by remember { mutableStateOf("Morning Task Call") }
    var scheduleHour by remember { mutableIntStateOf(8) }
    var scheduleMinute by remember { mutableIntStateOf(0) }
    var repeatDaily by remember { mutableStateOf(true) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ForestElevated.copy(alpha = 0.72f))
                    .border(0.8.dp, EmeraldHairline, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "CALL ME • TASK BRIEFINGS (${state.schedules.size})",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = EmeraldNeon,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    OutlinedButton(
                        onClick = onCallMeNow,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("call_me_now_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = EmeraldNeon),
                        border = androidx.compose.foundation.BorderStroke(1.dp, EmeraldNeon),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Call,
                            contentDescription = "Trigger briefing call now",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("CALL NOW", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedTextField(
                    value = scheduleLabel,
                    onValueChange = { scheduleLabel = it },
                    label = { Text("Call label", color = HudTextMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldNeon,
                        unfocusedBorderColor = EmeraldSubtleBorder,
                        focusedTextColor = HudTextPrimary,
                        unfocusedTextColor = HudTextPrimary,
                        cursorColor = EmeraldNeon,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { scheduleHour = (scheduleHour + 23) % 24 }) {
                            Icon(Icons.Outlined.Remove, contentDescription = "Decrease hour", tint = EmeraldBright)
                        }
                        Text(
                            text = String.format(Locale.US, "%02d", scheduleHour),
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = EmeraldNeon,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                        IconButton(onClick = { scheduleHour = (scheduleHour + 1) % 24 }) {
                            Icon(Icons.Outlined.Add, contentDescription = "Increase hour", tint = EmeraldBright)
                        }
                        Text(":", color = EmeraldNeon, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { scheduleMinute = (scheduleMinute + 55) % 60 }) {
                            Icon(Icons.Outlined.Remove, contentDescription = "Decrease minute", tint = EmeraldBright)
                        }
                        Text(
                            text = String.format(Locale.US, "%02d", scheduleMinute),
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = EmeraldNeon,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                        IconButton(onClick = { scheduleMinute = (scheduleMinute + 5) % 60 }) {
                            Icon(Icons.Outlined.Add, contentDescription = "Increase minute", tint = EmeraldBright)
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Daily", style = MaterialTheme.typography.labelSmall.copy(color = HudTextSecondary))
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(
                            checked = repeatDaily,
                            onCheckedChange = { repeatDaily = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = VoidBlack,
                                checkedTrackColor = EmeraldNeon,
                                uncheckedThumbColor = HudTextMuted,
                                uncheckedTrackColor = VoidBlack,
                            ),
                        )
                    }
                }

                Button(
                    onClick = {
                        onAddSchedule(scheduleLabel, scheduleHour, scheduleMinute, repeatDaily)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("add_schedule_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldNeon,
                        contentColor = VoidBlack,
                    ),
                ) {
                    Text("SCHEDULE BRIEFING CALL", fontWeight = FontWeight.Bold)
                }
            }
        }

        items(state.schedules, key = { "sched_${it.id}" }) { sched ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(ForestElevated.copy(alpha = 0.6f))
                    .border(0.5.dp, if (sched.enabled) EmeraldNeon else EmeraldSubtleBorder, RoundedCornerShape(6.dp))
                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = String.format(Locale.US, "%02d:%02d  •  %s", sched.hour, sched.minute, sched.label),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            color = HudTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Text(
                        text = if (sched.repeatDaily) "Repeats daily • Reads today's tasks" else "One-time call briefing",
                        style = MaterialTheme.typography.labelSmall.copy(color = HudTextMuted),
                    )
                }
                Switch(
                    checked = sched.enabled,
                    onCheckedChange = { onToggleSchedule(sched.id, it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = VoidBlack,
                        checkedTrackColor = EmeraldNeon,
                        uncheckedThumbColor = HudTextMuted,
                        uncheckedTrackColor = VoidBlack,
                    ),
                )
                IconButton(onClick = { onDeleteSchedule(sched.id) }) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete schedule",
                        tint = HudTextMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "ACTIVE TASKS, NOTES, GOALS (${state.tasks.size})",
                style = MaterialTheme.typography.labelMedium.copy(color = EmeraldBright),
            )
        }
        if (state.tasks.isEmpty()) {
            item {
                EmptyHudNote("No tasks saved yet. Say \"Add task review my code\" or \"Take note buy sensor kit\".")
            }
        } else {
            items(state.tasks, key = { "task_${it.id}" }) { task ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ForestElevated.copy(alpha = 0.6f))
                        .border(0.5.dp, EmeraldSubtleBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { onToggleTask(task.id, !task.isCompleted) }) {
                        Icon(
                            imageVector = if (task.isCompleted) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                            contentDescription = "Toggle task completion",
                            tint = if (task.isCompleted) EmeraldNeon else HudTextMuted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = task.title,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                color = if (task.isCompleted) HudTextMuted else HudTextPrimary,
                                textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                            ),
                        )
                        Text(
                            text = task.type,
                            style = MaterialTheme.typography.labelSmall.copy(color = EmeraldBright),
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "LONG-TERM MEMORY VAULT (${state.memories.size})",
                style = MaterialTheme.typography.labelMedium.copy(color = EmeraldBright),
            )
        }
        if (state.memories.isEmpty()) {
            item {
                EmptyHudNote("Say \"Remember my favorite language is Kotlin\" to store offline memory.")
            }
        } else {
            items(state.memories, key = { "mem_${it.id}" }) { memory ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ForestElevated.copy(alpha = 0.6f))
                        .border(0.5.dp, EmeraldSubtleBorder, RoundedCornerShape(6.dp))
                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = memory.key.uppercase(Locale.getDefault()),
                            style = MaterialTheme.typography.labelSmall.copy(color = EmeraldNeon),
                        )
                        Text(
                            text = memory.value,
                            style = MaterialTheme.typography.bodyLarge.copy(color = HudTextPrimary),
                        )
                    }
                    IconButton(onClick = { onDeleteMemory(memory.id) }) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete memory entry",
                            tint = HudTextMuted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLensContent(state: JavriesUiState) {
    val t = state.telemetry
    val report = remember(t, state.tasks, state.hubStatus) {
        PredictiveEngine.analyze(t, state.tasks, state.hubStatus)
    }
    val scoreColor = when {
        report.healthScore >= 80 -> EmeraldNeon
        report.healthScore >= 50 -> HudAmberAlert
        else -> HudCoralError
    }
    val rows = listOf(
        "Power Core (Battery)" to "${t.batteryPercent}% (${if (t.isCharging) "Charging" else "Discharging"})",
        "Estimated Runtime" to report.batteryEstimateText,
        "Thermal Sensor" to String.format(Locale.US, "%.1f °C", t.batteryTempC),
        "RAM Utilization" to "${t.ramUsedPercent}% used",
        "Internal Storage" to "${t.storageFreeGb} GB free",
        "Network Link" to if (state.offlineMode) "Private Offline Mode" else t.networkStatus,
        "Smart Home Hub" to state.hubStatus,
        "Media Volume" to "${t.volumePercent}%",
        "HUD Brightness" to "${t.brightnessPercent}%",
        "Flashlight" to if (t.flashlightOn) "ACTIVE" else "OFF",
        "Accelerometer" to String.format(Locale.US, "%.2f m/s²", t.accelMagnitude),
        "Ambient Light" to if (t.lightLux >= 0f) String.format(Locale.US, "%.0f lux", t.lightLux) else "N/A",
        "Voice Engine" to "English Deep Baritone + Doom Intro",
        "AI Core" to "Firebase AI Logic + Offline Core",
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ForestElevated.copy(alpha = 0.78f))
                    .border(1.dp, scoreColor.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "PREDICTIVE SYSTEM READINESS",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = EmeraldBright,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Text(
                        text = "${report.healthScore} / 100",
                        style = MaterialTheme.typography.titleLarge.copy(
                            color = scoreColor,
                            fontWeight = FontWeight.ExtraBold,
                        ),
                    )
                }
                Text(
                    text = "Computed live from device battery, thermal, RAM, storage, and network sensors.",
                    style = MaterialTheme.typography.labelSmall.copy(color = HudTextMuted),
                )
                report.recommendations.forEach { rec ->
                    Text(
                        text = "• $rec",
                        style = MaterialTheme.typography.bodySmall.copy(color = HudTextPrimary),
                    )
                }
            }
        }
        items(rows) { (k, v) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(ForestElevated.copy(alpha = 0.55f))
                    .border(0.5.dp, EmeraldSubtleBorder, RoundedCornerShape(6.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = k, style = MaterialTheme.typography.labelMedium.copy(color = HudTextMuted))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = v,
                    style = MaterialTheme.typography.labelLarge.copy(
                        color = HudTextPrimary,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (report.prioritizedTasks.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "PRIORITIZED OBJECTIVES (${report.prioritizedTasks.size})",
                    style = MaterialTheme.typography.labelMedium.copy(color = EmeraldNeon, fontWeight = FontWeight.Bold),
                )
            }
            items(report.prioritizedTasks.take(5), key = { "prio_${it.task.id}" }) { p ->
                val tierColor = when (p.tier) {
                    "CRITICAL" -> HudCoralError
                    "HIGH" -> HudAmberAlert
                    else -> EmeraldBright
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ForestElevated.copy(alpha = 0.55f))
                        .border(0.5.dp, tierColor.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = p.task.title,
                        style = MaterialTheme.typography.bodyMedium.copy(color = HudTextPrimary),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = p.tier,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = tierColor,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun IotLensContent(
    state: JavriesUiState,
    onToggleIot: (String, Boolean) -> Unit,
    onToggleAllRelays: (Boolean) -> Unit,
    onSaveHubUrl: (String) -> Unit,
    onProbeHubNow: () -> Unit,
) {
    var draftHubUrl by remember(state.hubBaseUrl) { mutableStateOf(state.hubBaseUrl) }
    val statusColor = when (state.hubStatus) {
        "CONNECTED" -> EmeraldNeon
        "SEARCHING" -> HudAmberAlert
        "OFFLINE" -> HudCoralError
        else -> HudTextMuted
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ForestElevated.copy(alpha = 0.72f))
                    .border(0.8.dp, EmeraldHairline, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Wifi,
                            contentDescription = "Smart home hub link",
                            tint = statusColor,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "AUTO-CONNECT HUB",
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = EmeraldNeon,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(statusColor.copy(alpha = 0.16f))
                            .border(0.7.dp, statusColor, RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = state.hubStatus,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = statusColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                            ),
                        )
                    }
                }

                OutlinedTextField(
                    value = draftHubUrl,
                    onValueChange = { draftHubUrl = it },
                    label = { Text("ESP32 / Pi Hub IP (e.g. 192.168.1.50)", color = HudTextMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldNeon,
                        unfocusedBorderColor = EmeraldSubtleBorder,
                        focusedTextColor = HudTextPrimary,
                        unfocusedTextColor = HudTextPrimary,
                        cursorColor = EmeraldNeon,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onSaveHubUrl(draftHubUrl) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("connect_hub_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldNeon,
                            contentColor = VoidBlack,
                        ),
                    ) {
                        Text("SAVE & CONNECT", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onProbeHubNow,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("probe_hub_button"),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = EmeraldBright),
                        border = androidx.compose.foundation.BorderStroke(1.dp, EmeraldSubtleBorder),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Auto-scan hub",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onToggleAllRelays(true) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("all_relays_on_button"),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = EmeraldNeon),
                        border = androidx.compose.foundation.BorderStroke(1.dp, EmeraldNeon),
                    ) {
                        Text("ALL ON", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { onToggleAllRelays(false) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("all_relays_off_button"),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = HudTextSecondary),
                        border = androidx.compose.foundation.BorderStroke(1.dp, EmeraldSubtleBorder),
                    ) {
                        Text("ALL OFF", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        items(state.iotNodes, key = { it.nodeId }) { node ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(ForestElevated.copy(alpha = 0.65f))
                    .border(
                        width = 0.8.dp,
                        color = if (node.isOn) EmeraldNeon else EmeraldSubtleBorder,
                        shape = RoundedCornerShape(6.dp),
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.titleMedium.copy(color = HudTextPrimary),
                    )
                    Text(
                        text = if (node.type == "SENSOR") node.reading.ifBlank { "Awaiting telemetry" }
                        else if (node.endpointUrl.isBlank()) "Local relay state • Ready for LAN URL"
                        else node.endpointUrl,
                        style = MaterialTheme.typography.labelSmall.copy(color = HudTextMuted),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (node.type != "SENSOR") {
                    Switch(
                        checked = node.isOn,
                        onCheckedChange = { onToggleIot(node.nodeId, it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = VoidBlack,
                            checkedTrackColor = EmeraldNeon,
                            uncheckedThumbColor = HudTextMuted,
                            uncheckedTrackColor = VoidBlack,
                            uncheckedBorderColor = EmeraldHairline,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun VisionLensContent(
    state: JavriesUiState,
    onOpenVisionPicker: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clickable(onClick = onOpenVisionPicker),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val bitmap = state.visionPreviewBitmap
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Selected image for JAVRIES vision analysis",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, EmeraldHairline, RoundedCornerShape(8.dp)),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(ForestElevated.copy(alpha = 0.5f))
                    .border(1.dp, EmeraldSubtleBorder, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoCamera,
                        contentDescription = "Tap to choose image for vision scan",
                        tint = EmeraldNeon,
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Tap anywhere here or say \"Open vision\"",
                        style = MaterialTheme.typography.bodyMedium.copy(color = HudTextSecondary),
                    )
                }
            }
        }

        if (state.visionBusy) {
            CircularProgressIndicator(
                color = EmeraldNeon,
                strokeWidth = 2.dp,
                modifier = Modifier.size(28.dp),
            )
        }

        Text(
            text = state.visionSummary.ifBlank {
                "Select any photo, document, QR code, or scene. JAVRIES will analyze objects, read text via OCR, and speak the answer."
            },
            style = MaterialTheme.typography.bodyLarge.copy(color = HudTextPrimary),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(ForestElevated.copy(alpha = 0.55f))
                .border(0.5.dp, EmeraldSubtleBorder, RoundedCornerShape(8.dp))
                .padding(14.dp),
        )
    }
}

@Composable
private fun LogsLensContent(state: JavriesUiState) {
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(state.logs, key = { it.id }) { log ->
            val dotColor = when (log.status) {
                "ERROR" -> HudCoralError
                "OFFLINE" -> HudOfflineTeal
                "PENDING" -> HudAmberAlert
                else -> EmeraldNeon
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(ForestElevated.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = fmt.format(Date(log.timestamp)),
                    style = MaterialTheme.typography.labelSmall.copy(color = HudTextMuted),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "[${log.module}]",
                    style = MaterialTheme.typography.labelSmall.copy(color = EmeraldBright),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = log.action,
                    style = MaterialTheme.typography.bodyMedium.copy(color = HudTextPrimary),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ChatLensContent(
    state: JavriesUiState,
    onQuickChatCommand: (String) -> Unit,
) {
    val quickPrompts = listOf(
        "Today's tasks",
        "Call me briefing",
        "Smart home",
        "Flashlight on",
        "System status",
        "Open catalogue",
    )
    val ordered = state.conversations.sortedBy { it.timestamp }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(quickPrompts) { prompt ->
                FilterChip(
                    selected = false,
                    onClick = { onQuickChatCommand(prompt) },
                    label = {
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.labelSmall.copy(color = EmeraldBright),
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = ForestElevated.copy(alpha = 0.7f),
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = false,
                        borderColor = EmeraldSubtleBorder,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        if (ordered.isEmpty()) {
            EmptyHudNote("Type below or tap the orb to speak. Voice and touch chat share the same AI brain and memory.")
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                items(ordered, key = { "chat_${it.id}_${it.timestamp}" }) { msg ->
                    val isUser = msg.role.equals("USER", ignoreCase = true)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth(0.84f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isUser) EmeraldNeon.copy(alpha = 0.14f)
                                    else ForestElevated.copy(alpha = 0.85f)
                                )
                                .border(
                                    0.7.dp,
                                    if (isUser) EmeraldNeon else EmeraldSubtleBorder,
                                    RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = if (isUser) "YOU" else "JAVRIES • ${msg.language}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isUser) EmeraldNeon else EmeraldBright,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = msg.message,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = HudTextPrimary,
                                    lineHeight = 19.sp,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyHudNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium.copy(color = HudTextMuted),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(ForestElevated.copy(alpha = 0.3f))
            .border(0.5.dp, EmeraldSubtleBorder, RoundedCornerShape(6.dp))
            .padding(12.dp),
    )
}
