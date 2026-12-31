package com.lyra.ai.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.ui.theme.LyraThemeTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

data class OrbitFeature(
    val label: String,
    val icon: ImageVector
)

@Composable
fun LyraOrb(
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
    isBurst: Boolean = false,
    orbitFeatures: List<OrbitFeature> = emptyList(),
    contentDescription: String = "LYRA glowing orb",
    onClick: (() -> Unit)? = null
) {
    val palette = LyraThemeTokens.palette
    val infiniteTransition = rememberInfiniteTransition(label = "lyra_orb_idle")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(18000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rotation"
    )
    val burstProgress by animateFloatAsState(
        targetValue = if (isBurst) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 140f),
        label = "burst_progress"
    )

    val rayAngles = remember { List(28) { i -> (i * (360f / 28f)) * (PI / 180f) } }

    Box(
        modifier = modifier
            .size(size)
            .semantics { this.contentDescription = contentDescription }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseRadius = (this.size.minDimension * 0.28f) * pulse

            // Outer ambient halo
            val haloAlphaBoost = if (palette.vividGlow) 1.25f else 0.7f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        palette.accentPurple.copy(alpha = ((0.44f + 0.16f * burstProgress) * haloAlphaBoost).coerceAtMost(0.68f)),
                        palette.accentStart.copy(alpha = (0.24f * haloAlphaBoost).coerceAtMost(0.42f)),
                        palette.accentEnd.copy(alpha = (0.10f * haloAlphaBoost).coerceAtMost(0.22f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = baseRadius * (2.25f + 0.48f * burstProgress)
                ),
                center = center,
                radius = baseRadius * (2.25f + 0.48f * burstProgress)
            )

            // Starburst rays and dots when burst is active
            if (burstProgress > 0.02f) {
                rayAngles.forEachIndexed { idx, angle ->
                    val dynamicAngle = angle + (rotation * PI / 180f) * 0.2
                    val startR = baseRadius * (0.95f + 0.2f * burstProgress)
                    val extraLen = if (idx % 2 == 0) 1.05f else 0.72f
                    val endR = baseRadius * (1.0f + extraLen * burstProgress * 1.15f)
                    val start = Offset(
                        center.x + (cos(dynamicAngle) * startR).toFloat(),
                        center.y + (sin(dynamicAngle) * startR).toFloat()
                    )
                    val end = Offset(
                        center.x + (cos(dynamicAngle) * endR).toFloat(),
                        center.y + (sin(dynamicAngle) * endR).toFloat()
                    )
                    val rayColor = when (idx % 3) {
                        0 -> palette.cyanGlow
                        1 -> palette.accentPurple
                        else -> palette.accentPink
                    }
                    drawLine(
                        color = rayColor.copy(alpha = 0.72f * burstProgress),
                        start = start,
                        end = end,
                        strokeWidth = (if (idx % 3 == 0) 2.2f else 1.2f) * density,
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = if (idx % 4 == 0) palette.yellowBadge else palette.accentEnd,
                        radius = (if (idx % 3 == 0) 2.6f else 1.5f) * density * burstProgress,
                        center = end,
                        alpha = 0.9f * burstProgress
                    )
                }
            }

            // Delicate orbital rings
            val ringRadius1 = baseRadius * (1.38f + 0.1f * burstProgress)
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        palette.accentEnd.copy(alpha = 0.52f),
                        palette.accentPurple.copy(alpha = 0.42f),
                        palette.accentPink.copy(alpha = 0.42f),
                        palette.accentEnd.copy(alpha = 0.52f)
                    ),
                    center = center
                ),
                radius = ringRadius1,
                center = center,
                style = Stroke(width = 1.4.dp.toPx())
            )
            val dotAngleRad = rotation * PI / 180.0
            val orbitDotPos = Offset(
                center.x + (cos(dotAngleRad) * ringRadius1).toFloat(),
                center.y + (sin(dotAngleRad) * ringRadius1).toFloat()
            )
            drawCircle(
                color = Color.White,
                radius = 3.8.dp.toPx(),
                center = orbitDotPos
            )

            // Main luminous sphere
            val sphereRadius = baseRadius * (1f - 0.14f * burstProgress)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White,
                        palette.cyanGlow,
                        palette.accentStart,
                        palette.accentPurple
                    ),
                    center = Offset(
                        center.x - sphereRadius * 0.22f,
                        center.y - sphereRadius * 0.24f
                    ),
                    radius = sphereRadius * 1.28f
                ),
                radius = sphereRadius,
                center = center
            )

            // Specular highlight arc
            drawCircle(
                color = Color.White.copy(alpha = 0.48f),
                radius = sphereRadius * 0.34f,
                center = Offset(
                    center.x - sphereRadius * 0.26f,
                    center.y - sphereRadius * 0.26f
                )
            )
        }

        // Orbiting feature icons shown once burst completes
        if (orbitFeatures.isNotEmpty() && burstProgress > 0.05f) {
            val orbitRadiusPx = with(androidx.compose.ui.platform.LocalDensity.current) {
                (size * 0.41f).toPx() * burstProgress
            }
            orbitFeatures.forEachIndexed { index, feature ->
                val angleDeg = -90f + index * (360f / orbitFeatures.size)
                val angleRad = angleDeg * PI / 180.0
                val x = (cos(angleRad) * orbitRadiusPx).roundToInt()
                val y = (sin(angleRad) * orbitRadiusPx).roundToInt()
                val chipAccent = when (index % 4) {
                    0 -> palette.cyanGlow
                    1 -> palette.accentPurple
                    2 -> palette.accentPink
                    else -> palette.accentEnd
                }
                Column(
                    modifier = Modifier
                        .offset { IntOffset(x, y) }
                        .alpha(burstProgress),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(palette.cardSurface.copy(alpha = 0.94f))
                            .border(1.3.dp, chipAccent.copy(alpha = 0.78f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = feature.icon,
                            contentDescription = feature.label,
                            tint = chipAccent,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = feature.label,
                        color = palette.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

private data class StarSpec(
    val xFraction: Float,
    val yFraction: Float,
    val radiusDp: Float,
    val speed: Float,
    val alphaBase: Float
)

@Composable
fun StarfieldBackground(
    modifier: Modifier = Modifier
) {
    val palette = LyraThemeTokens.palette
    val stars = remember {
        val rng = Random(42)
        List(58) {
            StarSpec(
                xFraction = rng.nextFloat(),
                yFraction = rng.nextFloat(),
                radiusDp = 0.8f + rng.nextFloat() * 1.9f,
                speed = 0.008f + rng.nextFloat() * 0.025f,
                alphaBase = 0.25f + rng.nextFloat() * 0.65f
            )
        }
    }
    val infiniteTransition = rememberInfiniteTransition(label = "stars")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(22000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "star_phase"
    )

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(palette.bgTop, palette.bgMid, palette.bgBottom)
                )
            )
    ) {
        stars.forEachIndexed { idx, star ->
            val y = ((star.yFraction - phase * star.speed * 10f) % 1f + 1f) % 1f
            val twinkle = 0.65f + 0.35f * sin((phase * 2 * PI + idx).toDouble()).toFloat()
            val starColor = when {
                idx % 9 == 0 -> palette.yellowBadge
                idx % 5 == 0 -> palette.accentPink
                else -> palette.cyanGlow
            }
            drawCircle(
                color = starColor,
                radius = star.radiusDp.dp.toPx(),
                center = Offset(star.xFraction * size.width, y * size.height),
                alpha = star.alphaBase * twinkle * (if (palette.isDark) 0.9f else 0.5f)
            )
        }
    }
}
