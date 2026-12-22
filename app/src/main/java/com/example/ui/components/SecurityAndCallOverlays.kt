package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldHairline
import com.example.ui.theme.EmeraldNeon
import com.example.ui.theme.EmeraldSubtleBorder
import com.example.ui.theme.ForestElevated
import com.example.ui.theme.ForestPanelSolid
import com.example.ui.theme.HudCoralError
import com.example.ui.theme.HudTextMuted
import com.example.ui.theme.HudTextPrimary
import com.example.ui.theme.HudTextSecondary
import com.example.ui.theme.VoidBlack

@Composable
fun IncomingBriefingCallOverlay(
    visible: Boolean,
    label: String,
    activeTaskCount: Int,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        val pulseTransition = rememberInfiniteTransition(label = "callPulse")
        val ringScale by pulseTransition.animateFloat(
            initialValue = 0.92f,
            targetValue = 1.18f,
            animationSpec = infiniteRepeatable(
                animation = tween(950, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "callRingScale",
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xF5021209),
                            Color(0xFA010804),
                            Color(0xF5021209),
                        )
                    )
                )
                .padding(horizontal = 24.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    text = "INCOMING VOICE BRIEFING",
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = EmeraldBright,
                        letterSpacing = 3.sp,
                    ),
                )
                Text(
                    text = "JAVRIES",
                    style = MaterialTheme.typography.displayLarge.copy(
                        color = EmeraldNeon,
                        letterSpacing = 8.sp,
                        fontSize = 34.sp,
                    ),
                )

                Spacer(modifier = Modifier.height(6.dp))

                Box(
                    modifier = Modifier.size(164.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(144.dp)
                            .scale(ringScale)
                            .clip(CircleShape)
                            .border(2.dp, EmeraldNeon.copy(alpha = 0.55f), CircleShape)
                            .background(EmeraldNeon.copy(alpha = 0.08f)),
                    )
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .clip(CircleShape)
                            .background(ForestElevated)
                            .border(2.dp, EmeraldNeon, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Call,
                            contentDescription = "JAVRIES calling",
                            tint = EmeraldNeon,
                            modifier = Modifier.size(44.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ForestPanelSolid.copy(alpha = 0.9f))
                        .border(1.dp, EmeraldSubtleBorder, RoundedCornerShape(10.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = label.ifBlank { "Daily Task Briefing" },
                        style = MaterialTheme.typography.titleMedium.copy(
                            color = HudTextPrimary,
                            fontWeight = FontWeight.Bold,
                        ),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (activeTaskCount > 0) {
                            "$activeTaskCount pending task${if (activeTaskCount == 1) "" else "s"} ready to read aloud"
                        } else {
                            "No pending tasks • Tap Answer for status briefing"
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(color = HudTextSecondary),
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onDecline,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .testTag("decline_briefing_call_button"),
                        shape = RoundedCornerShape(28.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = HudCoralError),
                        border = androidx.compose.foundation.BorderStroke(1.dp, HudCoralError),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CallEnd,
                            contentDescription = "Decline call",
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("DECLINE", fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = onAnswer,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .testTag("answer_briefing_call_button"),
                        shape = RoundedCornerShape(28.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldNeon,
                            contentColor = VoidBlack,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Call,
                            contentDescription = "Answer call",
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("ANSWER", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun SecurityLockOverlay(
    visible: Boolean,
    onUnlockClick: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(
                            Color(0xF8041A0C),
                            Color(0xFD010703),
                        )
                    )
                )
                .padding(horizontal = 24.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 400.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(ForestPanelSolid.copy(alpha = 0.96f))
                    .border(1.dp, EmeraldHairline, RoundedCornerShape(14.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(ForestElevated)
                        .border(1.5.dp, EmeraldNeon, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = "JAVRIES vault locked",
                        tint = EmeraldNeon,
                        modifier = Modifier.size(34.dp),
                    )
                }

                Text(
                    text = "VAULT LOCKED",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        color = EmeraldNeon,
                        letterSpacing = 4.sp,
                        fontSize = 20.sp,
                    ),
                )
                Text(
                    text = "Your memories, tasks, chats, and smart home controls are protected. Verify with your device fingerprint, face, or PIN to unlock.",
                    style = MaterialTheme.typography.bodyMedium.copy(color = HudTextSecondary),
                    textAlign = TextAlign.Center,
                )

                Button(
                    onClick = onUnlockClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("unlock_vault_button"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldNeon,
                        contentColor = VoidBlack,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Fingerprint,
                        contentDescription = "Unlock with fingerprint or PIN",
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("UNLOCK WITH BIOMETRICS / PIN", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onOpenSecuritySettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("open_security_settings_button"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = EmeraldBright),
                    border = androidx.compose.foundation.BorderStroke(1.dp, EmeraldSubtleBorder),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "Open Android security settings",
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("ANDROID SCREEN LOCK SETTINGS", fontSize = 12.sp)
                }

                Text(
                    text = "Note: For Android security, apps cannot silently bypass or lock your phone's OS lock screen. This vault secures JAVRIES data using your real device screen lock.",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = HudTextMuted,
                        lineHeight = 14.sp,
                    ),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
