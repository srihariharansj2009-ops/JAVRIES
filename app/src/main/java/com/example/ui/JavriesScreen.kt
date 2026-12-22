package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.GreenHolographicOrb
import com.example.ui.components.HudBottomTelemetryStrip
import com.example.ui.components.HudSystemStatusCard
import com.example.ui.components.HudTopHeader
import com.example.ui.components.IncomingBriefingCallOverlay
import com.example.ui.components.SecurityLockOverlay
import com.example.ui.components.VoiceLensOverlay
import com.example.ui.components.VoiceWaveformVisualizer
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.EmeraldHairline
import com.example.ui.theme.EmeraldNeon
import com.example.ui.theme.EmeraldSubtleBorder
import com.example.ui.theme.ForestPanel
import com.example.ui.theme.HudAmberAlert
import com.example.ui.theme.HudTextMuted
import com.example.ui.theme.HudTextPrimary
import com.example.ui.theme.HudTextSecondary
import com.example.ui.theme.VoidBlack

@Composable
fun JavriesScreen(
    state: JavriesUiState,
    onOrbTap: () -> Unit,
    onOpenLens: (VoiceLens) -> Unit,
    onDismissLens: () -> Unit,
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
    onAnswerBriefing: () -> Unit,
    onDeclineBriefing: () -> Unit,
    onLockVault: () -> Unit,
    onUnlockVault: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    onChatInputChanged: (String) -> Unit,
    onSendChat: (String) -> Unit,
    onOpenVisionPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFF04140A),
                        0.55f to VoidBlack,
                        1.0f to Color.Black,
                    ),
                ),
            )
            .drawBehind {
                // Ultra-subtle holographic grid scanlines
                val step = 36.dp.toPx()
                var y = 0f
                while (y < size.height) {
                    drawLine(
                        color = EmeraldGlow.copy(alpha = 0.03f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f,
                    )
                    y += step
                }
            }
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val isWide = maxWidth >= 680.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // Top HUD Header Bar
            HudTopHeader(orbState = state.orbState)

            // Center Stage: Pure voice-first zero-clutter HUD
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (isWide) {
                    ExpandedHudLayout(state = state, onOrbTap = onOrbTap)
                } else {
                    CompactHudLayout(state = state, onOrbTap = onOrbTap)
                }

                // Safety Confirmation Banner (pure voice: "Say yes or cancel")
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.pendingConfirmation != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp, start = 20.dp, end = 20.dp),
                ) {
                    state.pendingConfirmation?.let { pending ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(ForestPanel)
                                .border(1.dp, HudAmberAlert, RoundedCornerShape(6.dp))
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = pending.prompt,
                                style = MaterialTheme.typography.labelMedium.copy(color = HudAmberAlert),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                // Voice-Opened Holographic Overlays (A–Z Catalogue, Memory, IoT, Vision, Diagnostics, Logs, Chat)
                VoiceLensOverlay(
                    state = state,
                    onDismiss = onDismissLens,
                    onToggleTask = onToggleTask,
                    onDeleteMemory = onDeleteMemory,
                    onToggleIot = onToggleIot,
                    onToggleAllRelays = onToggleAllRelays,
                    onSaveHubUrl = onSaveHubUrl,
                    onProbeHubNow = onProbeHubNow,
                    onAddSchedule = onAddSchedule,
                    onToggleSchedule = onToggleSchedule,
                    onDeleteSchedule = onDeleteSchedule,
                    onCallMeNow = onCallMeNow,
                    onQuickChatCommand = { onSendChat(it) },
                    onOpenVisionPicker = onOpenVisionPicker,
                )
            }

            // Bottom Waveform Visualizer + Live Voice & Touch Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                VoiceWaveformVisualizer(
                    amplitude = state.audioAmplitude,
                    orbState = state.orbState,
                )
                Spacer(modifier = Modifier.height(2.dp))
                if (state.statusBanner.isNotBlank()) {
                    Text(
                        text = state.statusBanner,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = HudAmberAlert,
                            fontSize = 9.sp,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }

                // Compact Quick Lens Strip (ORB, TASKS, CHAT, HOME, LOCK)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuickLensTab("ORB", state.activeLens == VoiceLens.NONE, "quick_lens_orb") {
                        onDismissLens()
                    }
                    QuickLensTab("TASKS", state.activeLens == VoiceLens.MEMORY, "quick_lens_tasks") {
                        onOpenLens(VoiceLens.MEMORY)
                    }
                    QuickLensTab("CHAT", state.activeLens == VoiceLens.CHAT, "quick_lens_chat") {
                        onOpenLens(VoiceLens.CHAT)
                    }
                    QuickLensTab("HOME", state.activeLens == VoiceLens.IOT, "quick_lens_home") {
                        onOpenLens(VoiceLens.IOT)
                    }
                    QuickLensTab("LOCK", false, "quick_lens_lock") {
                        onLockVault()
                    }
                }

                // Always-Available Touch Chatbot + Voice Input Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconButton(
                        onClick = onOrbTap,
                        modifier = Modifier.testTag("mic_toggle_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Mic,
                            contentDescription = "Speak to JAVRIES",
                            tint = if (state.orbState == OrbState.LISTENING) EmeraldNeon else EmeraldBright,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    OutlinedTextField(
                        value = state.chatInputText,
                        onValueChange = onChatInputChanged,
                        placeholder = {
                            Text(
                                text = if (state.language == "TA") "பேசவும் அல்லது தட்டச்சு செய்யவும்..." else "Speak or type to JAVRIES...",
                                style = MaterialTheme.typography.bodyMedium.copy(color = HudTextMuted),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSendChat(state.chatInputText) }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = EmeraldNeon,
                            unfocusedBorderColor = EmeraldSubtleBorder,
                            focusedTextColor = HudTextPrimary,
                            unfocusedTextColor = HudTextPrimary,
                            cursorColor = EmeraldNeon,
                            focusedContainerColor = ForestPanel,
                            unfocusedContainerColor = ForestPanel,
                        ),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("chat_input_field"),
                    )
                    IconButton(
                        onClick = { onSendChat(state.chatInputText) },
                        modifier = Modifier.testTag("send_chat_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Send,
                            contentDescription = "Send command to JAVRIES",
                            tint = if (state.chatInputText.isNotBlank()) EmeraldNeon else HudTextMuted,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            // Bottom Telemetry Strip
            HudBottomTelemetryStrip(
                telemetry = state.telemetry,
                offlineMode = state.offlineMode,
            )
        }

        // Full-Screen Incoming Voice Briefing Call Overlay
        IncomingBriefingCallOverlay(
            visible = state.incomingBriefingLabel != null,
            label = state.incomingBriefingLabel.orEmpty(),
            activeTaskCount = state.tasks.count { !it.isCompleted },
            onAnswer = onAnswerBriefing,
            onDecline = onDeclineBriefing,
        )

        // Full-Screen Security Vault Lock Overlay
        SecurityLockOverlay(
            visible = state.isSessionLocked,
            onUnlockClick = onUnlockVault,
            onOpenSecuritySettings = onOpenSecuritySettings,
        )
    }
}

@Composable
private fun QuickLensTab(
    label: String,
    active: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(tag),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = if (active) EmeraldNeon else HudTextMuted,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                letterSpacing = 1.2.sp,
                fontSize = 10.sp,
            ),
        )
    }
}

@Composable
private fun CompactHudLayout(
    state: JavriesUiState,
    onOrbTap: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Brand Identity Block (matching sleek second reference style)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 10.dp),
        ) {
            Text(
                text = "PERSONAL AI AGENT",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = HudTextMuted,
                    letterSpacing = 3.2.sp,
                ),
            )
            Text(
                text = "JAVRIES",
                style = MaterialTheme.typography.displayLarge.copy(
                    color = EmeraldNeon,
                    letterSpacing = 8.sp,
                    fontSize = 32.sp,
                ),
            )
        }

        // Centerpiece 100% Green Holographic Orb
        GreenHolographicOrb(
            orbState = state.orbState,
            audioAmplitude = state.audioAmplitude,
            onOrbTap = onOrbTap,
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .widthIn(max = 360.dp),
        )

        // Floating Live Voice Transcript (Zero buttons!)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val activeHeard = state.partialTranscript.ifBlank { state.lastUserTranscript }
            if (activeHeard.isNotBlank()) {
                Text(
                    text = "YOU: \"$activeHeard\"",
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = EmeraldBright,
                        fontSize = 11.sp,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ForestPanel)
                    .border(0.7.dp, EmeraldSubtleBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    text = if (state.isSessionLocked) "Session locked. Tap the orb to unlock." else state.lastJavriesReply,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        color = HudTextPrimary,
                        lineHeight = 22.sp,
                    ),
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Compact inline Status Readout Strip
            HudSystemStatusCard(
                telemetry = state.telemetry,
                language = state.language,
                offlineMode = state.offlineMode,
                memoryCount = state.memories.size,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ExpandedHudLayout(
    state: JavriesUiState,
    onOrbTap: () -> Unit,
) {
    // Echoes the widescreen composition of the user's attached JARVIS HUD image
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Left: Brand + live transcript
        Column(
            modifier = Modifier
                .weight(0.30f)
                .padding(end = 16.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "MAKE YOUR OWN",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = HudTextMuted,
                    letterSpacing = 3.sp,
                ),
            )
            Text(
                text = "JAVRIES",
                style = MaterialTheme.typography.displayLarge.copy(
                    color = EmeraldNeon,
                    fontSize = 36.sp,
                    letterSpacing = 6.sp,
                ),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(1.dp)
                    .background(EmeraldHairline),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "VOICE ASSISTANT",
                style = MaterialTheme.typography.labelLarge.copy(
                    color = HudTextSecondary,
                    letterSpacing = 3.sp,
                ),
            )
            Spacer(modifier = Modifier.height(16.dp))
            val activeHeard = state.partialTranscript.ifBlank { state.lastUserTranscript }
            if (activeHeard.isNotBlank()) {
                Text(
                    text = "\"$activeHeard\"",
                    style = MaterialTheme.typography.labelMedium.copy(color = EmeraldBright),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            Text(
                text = state.lastJavriesReply,
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = HudTextPrimary,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Center: Large glowing green holographic orb
        Box(
            modifier = Modifier.weight(0.40f),
            contentAlignment = Alignment.Center,
        ) {
            GreenHolographicOrb(
                orbState = state.orbState,
                audioAmplitude = state.audioAmplitude,
                onOrbTap = onOrbTap,
                modifier = Modifier.widthIn(max = 360.dp),
            )
        }

        // Right: System Status Card
        Box(
            modifier = Modifier
                .weight(0.30f)
                .padding(start = 16.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            HudSystemStatusCard(
                telemetry = state.telemetry,
                language = state.language,
                offlineMode = state.offlineMode,
                memoryCount = state.memories.size,
                modifier = Modifier.widthIn(max = 260.dp),
            )
        }
    }
}
