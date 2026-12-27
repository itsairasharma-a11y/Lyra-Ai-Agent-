package com.lyra.ai.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.lyra.ai.core.voice.LiveVoiceState

/**
 * In-app Compose fallback rainbow glow border shown whenever live voice is active
 * and the user has not granted SYSTEM_ALERT_WINDOW ("Display over other apps").
 */
@Composable
fun RainbowGlowBorderOverlay(
    state: LiveVoiceState,
    amplitude: Float,
    muted: Boolean,
    modifier: Modifier = Modifier
) {
    val visible = !muted && state in setOf(
        LiveVoiceState.LISTENING,
        LiveVoiceState.THINKING,
        LiveVoiceState.SPEAKING
    )
    if (!visible) return

    val durationMs = when (state) {
        LiveVoiceState.THINKING -> 2200
        LiveVoiceState.SPEAKING -> 3200
        else -> 5400
    }
    val transition = rememberInfiniteTransition(label = "in_app_rainbow_glow")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rainbow_angle"
    )

    val rainbowColors = listOf(
        Color(0xFFFF4D6D),
        Color(0xFFFF9E00),
        Color(0xFFFFD60A),
        Color(0xFF39D98A),
        Color(0xFF00E5FF),
        Color(0xFF3B9BFF),
        Color(0xFF9B5DE5),
        Color(0xFFFF4D6D)
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val coreWidth = if (state == LiveVoiceState.SPEAKING) {
            (5.dp + (amplitude.coerceIn(0f, 1f) * 4f).dp).toPx()
        } else {
            5.dp.toPx()
        }
        val glowWidth = if (state == LiveVoiceState.SPEAKING) {
            (16.dp + (amplitude.coerceIn(0f, 1f) * 10f).dp).toPx()
        } else {
            14.dp.toPx()
        }
        val inset = coreWidth / 2f + 1.dp.toPx()
        val rectSize = Size(size.width - inset * 2f, size.height - inset * 2f)
        val corner = CornerRadius(32.dp.toPx(), 32.dp.toPx())
        val sweepBrush = Brush.sweepGradient(
            colors = rainbowColors,
            center = Offset(size.width / 2f, size.height / 2f)
        )

        rotate(degrees = angle, pivot = Offset(size.width / 2f, size.height / 2f)) {
            drawRoundRect(
                brush = sweepBrush,
                topLeft = Offset(inset, inset),
                size = rectSize,
                cornerRadius = corner,
                style = Stroke(width = glowWidth),
                alpha = if (state == LiveVoiceState.SPEAKING) 0.42f else 0.28f
            )
            drawRoundRect(
                brush = sweepBrush,
                topLeft = Offset(inset, inset),
                size = rectSize,
                cornerRadius = corner,
                style = Stroke(width = coreWidth),
                alpha = if (state == LiveVoiceState.SPEAKING) 0.96f else 0.8f
            )
        }
    }
}
