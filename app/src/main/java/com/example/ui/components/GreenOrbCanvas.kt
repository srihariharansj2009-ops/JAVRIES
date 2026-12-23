package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.R
import com.example.ui.OrbState
import kotlin.math.sin

@Composable
fun GreenHolographicOrb(
    orbState: OrbState,
    audioAmplitude: Float,
    onOrbTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "javries_live_orb")

    val baseSpin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orb_spin",
    )

    val breathPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3_200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orb_breath_phase",
    )

    val sway by infinite.animateFloat(
        initialValue = -6f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4_200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "orb_sway",
    )

    val smoothAmp by animateFloatAsState(
        targetValue = audioAmplitude.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 360f),
        label = "orb_amp",
    )

    val spinMultiplier = when (orbState) {
        OrbState.THINKING -> 2.8f
        OrbState.SPEAKING -> 1.8f
        OrbState.LISTENING -> 1.45f
        OrbState.ALERT -> 2.0f
        OrbState.OFFLINE -> 0.45f
        else -> 1.0f
    }

    val breathAmount = when (orbState) {
        OrbState.SPEAKING -> 0.045f
        OrbState.LISTENING -> 0.038f
        OrbState.THINKING -> 0.03f
        else -> 0.022f
    }

    val liveScale = 0.94f + (sin(breathPhase) * breathAmount) + (smoothAmp * 0.11f)
    val liveAlpha = (0.90f + (sin(breathPhase) * 0.07f) + (smoothAmp * 0.08f)).coerceIn(0.82f, 1.0f)

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .aspectRatio(1f)
            .testTag("javries_orb_core")
            .semantics {
                contentDescription =
                    "JAVRIES live holographic orb, status ${orbState.label}. Tap to speak or interrupt."
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onOrbTap,
            ),
    ) {
        // Exact user-supplied orb image animated live via hardware-accelerated graphicsLayer.
        Image(
            painter = painterResource(id = R.drawable.javries_orb_exact),
            contentDescription = "JAVRIES live holographic orb",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = liveScale
                    scaleY = liveScale
                    rotationZ = (baseSpin * spinMultiplier) % 360f
                    translationY = sway
                    alpha = liveAlpha
                }
                .clip(CircleShape),
        )
    }
}
