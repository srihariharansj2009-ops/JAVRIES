package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.ui.components.GreenHolographicOrb
import com.example.ui.components.IncomingBriefingCallOverlay
import com.example.ui.components.OrbChatConsole
import com.example.ui.components.SecurityLockOverlay
import com.example.ui.components.VoiceLensOverlay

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
    @Suppress("UNUSED_PARAMETER") onLockVault: () -> Unit,
    onUnlockVault: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    onChatInputChanged: (String) -> Unit,
    onSendChat: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onSetChatMode: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onToggleLanguage: () -> Unit,
    onStopSpeaking: () -> Unit,
    onNewChat: () -> Unit,
    onRegenerate: () -> Unit,
    onToggleVoiceReplies: () -> Unit,
    onSpeakMessage: (String) -> Unit,
    onOpenVisionPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chatOpen = state.activeLens == VoiceLens.CHAT || state.activeLens == VoiceLens.VISION
    val hudPanelOpen = state.activeLens == VoiceLens.CATALOG ||
        state.activeLens == VoiceLens.STATUS ||
        state.activeLens == VoiceLens.MEMORY ||
        state.activeLens == VoiceLens.IOT ||
        state.activeLens == VoiceLens.LOGS

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // Pure black landing screen with ONLY the live moving green orb
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center,
        ) {
            val maxOrbSize = minOf(maxWidth, maxHeight) * 0.88f

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                GreenHolographicOrb(
                    orbState = state.orbState,
                    audioAmplitude = state.audioAmplitude,
                    onOrbTap = {
                        onOpenLens(VoiceLens.CHAT)
                    },
                    modifier = Modifier.widthIn(max = maxOrbSize.coerceAtMost(420.dp)),
                )
            }
        }

        // Black & Grey ChatGPT Chatbot inside the orb
        AnimatedVisibility(
            visible = chatOpen,
            enter = fadeIn() + scaleIn(initialScale = 0.88f, animationSpec = spring(dampingRatio = 0.8f)),
            exit = fadeOut() + scaleOut(targetScale = 0.90f),
        ) {
            OrbChatConsole(
                state = state,
                onCloseToOrb = onDismissLens,
                onMicToggle = onOrbTap,
                onStopSpeaking = onStopSpeaking,
                onInputChanged = onChatInputChanged,
                onSend = onSendChat,
                onNewChat = onNewChat,
                onRegenerate = onRegenerate,
                onToggleVoiceReplies = onToggleVoiceReplies,
                onSpeakMessage = onSpeakMessage,
                onOpenVisionPicker = onOpenVisionPicker,
            )
        }

        // Voice-triggered holographic HUD panels (71-feature matrix, diagnostics, memory, smart home, logs)
        if (hudPanelOpen) {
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
                onQuickChatCommand = { cmd -> onSendChat(cmd) },
                onOpenVisionPicker = onOpenVisionPicker,
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            )
        }

        // Only shown if a scheduled briefing call is actively ringing
        IncomingBriefingCallOverlay(
            visible = state.incomingBriefingLabel != null,
            label = state.incomingBriefingLabel.orEmpty(),
            activeTaskCount = state.tasks.count { !it.isCompleted },
            onAnswer = onAnswerBriefing,
            onDecline = onDeclineBriefing,
        )

        // Only shown if the vault is explicitly locked
        SecurityLockOverlay(
            visible = state.isSessionLocked,
            onUnlockClick = onUnlockVault,
            onOpenSecuritySettings = onOpenSecuritySettings,
        )
    }
}
