package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.device.DeviceTelemetry
import com.example.ui.OrbState
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.EmeraldHairline
import com.example.ui.theme.EmeraldNeon
import com.example.ui.theme.EmeraldSubtleBorder
import com.example.ui.theme.ForestPanel
import com.example.ui.theme.HudAmberAlert
import com.example.ui.theme.HudOfflineTeal
import com.example.ui.theme.HudTextMuted
import com.example.ui.theme.HudTextPrimary
import com.example.ui.theme.HudTextSecondary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun HudTopHeader(
    orbState: OrbState,
    modifier: Modifier = Modifier,
) {
    var timeText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val dateFmt = SimpleDateFormat("EEE MMM dd", Locale.getDefault())
        while (true) {
            val now = Date()
            timeText = timeFmt.format(now)
            dateText = dateFmt.format(now).uppercase(Locale.getDefault())
            delay(15_000L)
        }
    }

    val stateColor = when (orbState) {
        OrbState.ALERT, OrbState.ERROR -> HudAmberAlert
        OrbState.OFFLINE -> HudOfflineTeal
        else -> EmeraldNeon
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: Brand + micro signal pips
            Column {
                Text(
                    text = "J.A.V.R.I.E.S",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 13.sp,
                        letterSpacing = 2.8.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = HudTextPrimary,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .height(2.dp)
                            .background(EmeraldNeon),
                    )
                    Box(
                        modifier = Modifier
                            .width(6.dp)
                            .height(2.dp)
                            .background(EmeraldBright.copy(alpha = 0.7f)),
                    )
                    Box(
                        modifier = Modifier
                            .width(6.dp)
                            .height(2.dp)
                            .background(EmeraldDim),
                    )
                }
            }

            // Center: Live state badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(ForestPanel)
                    .border(1.dp, EmeraldSubtleBorder, RoundedCornerShape(4.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(stateColor),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = orbState.label,
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.4.sp),
                    color = stateColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Right: Clock & date
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        color = HudTextPrimary,
                    ),
                )
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        color = HudTextMuted,
                    ),
                )
            }
        }
        HorizontalDivider(
            thickness = 1.dp,
            color = EmeraldSubtleBorder,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

@Composable
fun HudSystemStatusCard(
    telemetry: DeviceTelemetry,
    language: String,
    offlineMode: Boolean,
    memoryCount: Int,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(ForestPanel)
            .border(1.dp, EmeraldHairline, RoundedCornerShape(6.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = "SYSTEM STATUS",
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 2.sp,
                color = EmeraldBright,
                fontWeight = FontWeight.Bold,
            ),
        )
        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(thickness = 0.5.dp, color = EmeraldSubtleBorder)
        Spacer(modifier = Modifier.height(6.dp))
        StatusRow("POWER CORE", "${telemetry.batteryPercent}%${if (telemetry.isCharging) " CHG" else ""}")
        StatusRow("MEMORY VAULT", "$memoryCount ITEMS")
        StatusRow("NETWORK", if (offlineMode) "OFFLINE" else telemetry.networkStatus)
        StatusRow("VOICE MODE", if (language == "TA") "TAMIL + EN" else "EN + TAMIL")
        StatusRow("MODULES", "208 READY")
    }
}

@Composable
private fun StatusRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(color = HudTextMuted, fontSize = 9.sp),
            maxLines = 1,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(
                color = HudTextSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

@Composable
fun VoiceWaveformVisualizer(
    amplitude: Float,
    orbState: OrbState,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "hud_wave")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 6.28318f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_300, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wave_phase",
    )

    val active = orbState == OrbState.LISTENING ||
        orbState == OrbState.SPEAKING ||
        orbState == OrbState.THINKING

    val barColor = when (orbState) {
        OrbState.ALERT, OrbState.ERROR -> HudAmberAlert
        OrbState.OFFLINE -> HudOfflineTeal
        else -> EmeraldNeon
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp),
    ) {
        val barCount = 35
        val centerIdx = barCount / 2f
        val spacing = size.width / barCount
        val centerY = size.height / 2f
        val maxHalfHeight = size.height * 0.45f

        for (i in 0 until barCount) {
            val distFromCenter = abs(i - centerIdx) / centerIdx
            val envelope = (1f - distFromCenter).coerceIn(0.1f, 1f)
            val baseHeight = if (active) {
                val harmonic = abs(sin(phase * 1.4f + i * 0.55f))
                val energy = (amplitude * 0.9f + 0.22f).coerceIn(0.22f, 1f)
                maxHalfHeight * envelope * (0.28f + 0.72f * harmonic) * energy
            } else {
                val idlePulse = abs(sin(phase * 0.5f + i * 0.4f))
                maxHalfHeight * envelope * (0.12f + 0.14f * idlePulse)
            }

            val x = spacing * i + spacing / 2f
            drawLine(
                color = barColor.copy(alpha = 0.35f + 0.65f * envelope),
                start = Offset(x, centerY - baseHeight),
                end = Offset(x, centerY + baseHeight),
                strokeWidth = (spacing * 0.34f).coerceAtLeast(2f),
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun HudBottomTelemetryStrip(
    telemetry: DeviceTelemetry,
    offlineMode: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(
            thickness = 1.dp,
            color = EmeraldSubtleBorder,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                TelemetryMetric("RAM", "${telemetry.ramUsedPercent}%")
                TelemetryMetric("BAT", "${telemetry.batteryPercent}%")
                TelemetryMetric("TMP", String.format(Locale.US, "%.0f°C", telemetry.batteryTempC))
                TelemetryMetric("VOL", "${telemetry.volumePercent}%")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (offlineMode || !telemetry.isConnected) "OFFLINE" else telemetry.networkStatus,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (offlineMode || !telemetry.isConnected) HudOfflineTeal else EmeraldBright,
                    ),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (offlineMode || !telemetry.isConnected) Icons.Outlined.WifiOff else Icons.Outlined.Wifi,
                    contentDescription = "Network connectivity status",
                    tint = if (offlineMode || !telemetry.isConnected) HudOfflineTeal else EmeraldNeon,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun TelemetryMetric(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, color = HudTextMuted),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.sp,
                color = HudTextPrimary,
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}
