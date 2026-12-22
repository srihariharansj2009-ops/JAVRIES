package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.ui.OrbState
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldCore
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.EmeraldMid
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.EmeraldNeon
import com.example.ui.theme.HudAmberAlert
import com.example.ui.theme.HudOfflineTeal
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun GreenHolographicOrb(
    orbState: OrbState,
    audioAmplitude: Float,
    onOrbTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "javries_orb")

    val slowSpin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 28_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "slow_spin",
    )

    val mediumCounterSpin by infinite.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "counter_spin",
    )

    val fastSpin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8_500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "fast_spin",
    )

    val breath by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "orb_breath",
    )

    val speedFactor = when (orbState) {
        OrbState.THINKING -> 2.8f
        OrbState.SPEAKING -> 1.8f
        OrbState.LISTENING -> 1.45f
        OrbState.OFFLINE -> 0.55f
        else -> 1.0f
    }

    val primaryGlow = when (orbState) {
        OrbState.ALERT, OrbState.ERROR -> HudAmberAlert
        OrbState.OFFLINE -> HudOfflineTeal
        else -> EmeraldNeon
    }

    val secondaryRing = when (orbState) {
        OrbState.ALERT, OrbState.ERROR -> Color(0xFF00E860)
        else -> EmeraldCore
    }

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .aspectRatio(1f)
            .testTag("javries_orb_core")
            .semantics {
                contentDescription = "JAVRIES holographic orb, status ${orbState.label}. Tap to speak or interrupt."
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onOrbTap,
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.46f
            val reactiveBoost = 1f + (audioAmplitude * 0.085f)
            val r = baseRadius * reactiveBoost

            // 1. Deep atmospheric radial emerald bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to primaryGlow.copy(alpha = 0.30f + audioAmplitude * 0.18f),
                        0.32f to EmeraldGlow.copy(alpha = 0.16f + audioAmplitude * 0.10f),
                        0.68f to EmeraldMid.copy(alpha = 0.08f),
                        1.0f to Color.Transparent,
                    ),
                    center = center,
                    radius = r * 1.18f,
                ),
                radius = r * 1.18f,
                center = center,
            )

            // 2. Outermost crisp thin ring + partial outer HUD arc
            rotate(degrees = slowSpin * speedFactor * 0.5f, pivot = center) {
                drawCircle(
                    color = primaryGlow.copy(alpha = 0.72f),
                    radius = r * 0.99f,
                    center = center,
                    style = Stroke(width = r * 0.012f),
                )
                drawArcSegments(
                    center = center,
                    radius = r * 0.945f,
                    strokeWidth = r * 0.022f,
                    color = primaryGlow,
                    segments = listOf(12f to 68f, 92f to 54f, 165f to 82f, 266f to 74f),
                    alpha = 0.90f,
                )
            }

            // 3. Outer radial tick ring with subtle rectangular HUD nodes
            rotate(degrees = mediumCounterSpin * speedFactor * 0.35f, pivot = center) {
                drawCircle(
                    color = secondaryRing.copy(alpha = 0.50f),
                    radius = r * 0.885f,
                    center = center,
                    style = Stroke(width = r * 0.008f),
                )
                drawArcSegments(
                    center = center,
                    radius = r * 0.84f,
                    strokeWidth = r * 0.036f,
                    color = secondaryRing,
                    segments = listOf(0f to 42f, 65f to 52f, 138f to 40f, 200f to 64f, 288f to 48f),
                    alpha = 0.85f,
                )
                // Small angled HUD node boxes along outer ring (matching reference orb)
                for (deg in listOf(38f, 128f, 218f, 308f)) {
                    rotate(degrees = deg, pivot = center) {
                        val boxTopLeft = Offset(center.x - r * 0.055f, center.y - r * 0.92f)
                        drawRect(
                            color = EmeraldBright.copy(alpha = 0.78f),
                            topLeft = boxTopLeft,
                            size = Size(r * 0.11f, r * 0.042f),
                            style = Stroke(width = r * 0.007f),
                        )
                    }
                }
            }

            // 4. Heavy segmented power ring (glowing solid bands)
            rotate(degrees = fastSpin * speedFactor * 0.35f, pivot = center) {
                drawArcSegments(
                    center = center,
                    radius = r * 0.74f,
                    strokeWidth = r * 0.052f,
                    color = primaryGlow,
                    segments = listOf(18f to 76f, 112f to 48f, 184f to 92f, 294f to 52f),
                    alpha = 0.88f,
                )
                // Soft inner glow trace
                drawCircle(
                    color = EmeraldBright.copy(alpha = 0.55f),
                    radius = r * 0.68f,
                    center = center,
                    style = Stroke(width = r * 0.009f),
                )
            }

            // 5. Dotted calibration ring (60 glowing micro-ticks)
            rotate(degrees = slowSpin * speedFactor, pivot = center) {
                val dotRadius = r * 0.60f
                val count = 60
                for (i in 0 until count) {
                    val angleRad = (i * (360.0 / count)) * PI / 180.0
                    val x = center.x + cos(angleRad).toFloat() * dotRadius
                    val y = center.y + sin(angleRad).toFloat() * dotRadius
                    val isAccent = i % 15 == 0
                    val dotSize = if (isAccent) r * 0.015f else r * 0.009f
                    drawCircle(
                        color = if (isAccent) EmeraldMint else EmeraldBright.copy(alpha = 0.85f),
                        radius = dotSize,
                        center = Offset(x, y),
                    )
                }
            }

            // 6. Four cardinal glowing emerald triangles pointing inward
            rotate(degrees = mediumCounterSpin * speedFactor * 0.25f, pivot = center) {
                val triDist = r * 0.575f
                val triSize = r * 0.068f
                for (deg in listOf(0f, 90f, 180f, 270f)) {
                    rotate(degrees = deg, pivot = center) {
                        val path = Path().apply {
                            moveTo(center.x, center.y - triDist + triSize * 0.55f)
                            lineTo(center.x - triSize * 0.52f, center.y - triDist - triSize * 0.45f)
                            lineTo(center.x + triSize * 0.52f, center.y - triDist - triSize * 0.45f)
                            close()
                        }
                        drawPath(path = path, color = EmeraldNeon.copy(alpha = 0.95f))
                    }
                }
            }

            // 7. Dashed precision reticle ring
            rotate(degrees = -slowSpin * speedFactor * 1.1f, pivot = center) {
                drawCircle(
                    color = EmeraldBright.copy(alpha = 0.72f),
                    radius = r * 0.46f,
                    center = center,
                    style = Stroke(
                        width = r * 0.012f,
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(r * 0.048f, r * 0.036f),
                            phase = 0f,
                        ),
                    ),
                )
            }

            // 8. Inner bracket frame (horizontal side clamps matching attached green orb)
            rotate(degrees = fastSpin * speedFactor * 0.12f, pivot = center) {
                val frameR = r * 0.34f
                drawCircle(
                    color = primaryGlow.copy(alpha = 0.88f),
                    radius = frameR,
                    center = center,
                    style = Stroke(width = r * 0.018f),
                )
                // Left & right angular brackets
                val bracketOuter = r * 0.415f
                val bracketSpan = r * 0.16f
                val stroke = Stroke(width = r * 0.014f, cap = StrokeCap.Round)
                val leftBracket = Path().apply {
                    moveTo(center.x - frameR * 0.78f, center.y - bracketSpan)
                    lineTo(center.x - bracketOuter, center.y - bracketSpan)
                    lineTo(center.x - bracketOuter, center.y + bracketSpan)
                    lineTo(center.x - frameR * 0.78f, center.y + bracketSpan)
                }
                val rightBracket = Path().apply {
                    moveTo(center.x + frameR * 0.78f, center.y - bracketSpan)
                    lineTo(center.x + bracketOuter, center.y - bracketSpan)
                    lineTo(center.x + bracketOuter, center.y + bracketSpan)
                    lineTo(center.x + frameR * 0.78f, center.y + bracketSpan)
                }
                drawPath(leftBracket, color = EmeraldNeon, style = stroke)
                drawPath(rightBracket, color = EmeraldNeon, style = stroke)

                // Cardinal radial tick hairlines
                val lineStroke = r * 0.011f
                drawLine(
                    color = EmeraldBright.copy(alpha = 0.9f),
                    start = Offset(center.x, center.y - r * 0.90f),
                    end = Offset(center.x, center.y - r * 0.78f),
                    strokeWidth = lineStroke,
                )
                drawLine(
                    color = EmeraldBright.copy(alpha = 0.9f),
                    start = Offset(center.x, center.y + r * 0.78f),
                    end = Offset(center.x, center.y + r * 0.90f),
                    strokeWidth = lineStroke,
                )
            }

            // 9. Innermost luminous orbital halo ring
            val coreScale = breath * (1f + audioAmplitude * 0.18f)
            drawCircle(
                color = EmeraldBright.copy(alpha = 0.85f),
                radius = r * 0.21f * coreScale,
                center = center,
                style = Stroke(width = r * 0.016f),
            )

            // 10. Radiant pale-mint green energy core
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to EmeraldMint,
                        0.30f to EmeraldBright,
                        0.62f to primaryGlow.copy(alpha = 0.9f),
                        0.88f to EmeraldGlow.copy(alpha = 0.28f),
                        1.0f to Color.Transparent,
                    ),
                    center = center,
                    radius = r * 0.18f * coreScale,
                ),
                radius = r * 0.18f * coreScale,
                center = center,
            )

            // Crisp bright inner pupil dot
            drawCircle(
                color = EmeraldMint,
                radius = r * 0.062f * coreScale,
                center = center,
            )
        }
    }
}

private fun DrawScope.drawArcSegments(
    center: Offset,
    radius: Float,
    strokeWidth: Float,
    color: Color,
    segments: List<Pair<Float, Float>>,
    alpha: Float,
) {
    val topLeft = Offset(center.x - radius, center.y - radius)
    val arcSize = Size(radius * 2f, radius * 2f)
    segments.forEach { (startAngle, sweepAngle) ->
        drawArc(
            color = color.copy(alpha = alpha),
            startAngle = startAngle,
            sweepAngle = sweepAngle,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
        )
    }
}
