package com.lyra.ai.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.ui.theme.LyraThemeTokens
import kotlinx.coroutines.delay

/**
 * Smooth breathing status dot with an expanding glow halo ring when active.
 */
@Composable
fun PulsingStatusDot(
    color: Color,
    active: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp
) {
    val transition = rememberInfiniteTransition(label = "pulsing_dot")
    val haloScale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 2.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "halo_scale"
    )
    val haloAlpha by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "halo_alpha"
    )

    Box(
        modifier = modifier.size(size * 2.1f),
        contentAlignment = Alignment.Center
    ) {
        if (active) {
            Box(
                modifier = Modifier
                    .size(size)
                    .scale(haloScale)
                    .alpha(haloAlpha)
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(color)
        )
    }
}

/**
 * Rhythmic three-dot wave indicator with cycling vibrant palette colors.
 */
@Composable
fun TypingWaveDots(
    modifier: Modifier = Modifier,
    dotSize: Dp = 5.5.dp,
    colors: List<Color>? = null
) {
    val palette = LyraThemeTokens.palette
    val dotColors = colors ?: listOf(palette.accentEnd, palette.accentPurple, palette.accentPink)
    val transition = rememberInfiniteTransition(label = "typing_wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        dotColors.take(3).forEachIndexed { index, color ->
            val offsetPhase = (phase + index * 0.22f) % 1f
            val wave = kotlin.math.sin(offsetPhase * 2f * Math.PI).toFloat().coerceAtLeast(0f)
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .offset(y = (-3.5f * wave).dp)
                    .scale(0.82f + 0.34f * wave)
                    .alpha(0.45f + 0.55f * wave)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

/**
 * Polished animated loading/status chip with shimmer sweep, breathing gradient border,
 * optional rotating icon or pulsing dot, and optional trailing wave dots.
 */
@Composable
fun LyraLoadChip(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    accentStart: Color? = null,
    accentEnd: Color? = null,
    animateIconSpin: Boolean = false,
    showWaveDots: Boolean = true,
    showShimmer: Boolean = true,
    compact: Boolean = false,
    testTag: String? = null
) {
    val palette = LyraThemeTokens.palette
    val c1 = accentStart ?: palette.accentStart
    val c2 = accentEnd ?: palette.accentEnd
    val c3 = palette.accentPink

    val transition = rememberInfiniteTransition(label = "load_chip")
    val shimmerProgress by transition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1550, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "chip_shimmer"
    )
    val iconRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "chip_icon_spin"
    )
    val borderGlow by transition.animateFloat(
        initialValue = 0.42f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "chip_border_glow"
    )

    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        c1.copy(alpha = if (palette.isDark) 0.24f else 0.14f),
                        c2.copy(alpha = if (palette.isDark) 0.20f else 0.12f)
                    )
                )
            )
            .then(
                if (showShimmer) {
                    Modifier.drawWithContent {
                        drawContent()
                        val sweepWidth = size.width * 0.45f
                        val startX = shimmerProgress * size.width - sweepWidth
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = if (palette.isDark) 0.18f else 0.34f),
                                    Color.Transparent
                                ),
                                start = Offset(startX, 0f),
                                end = Offset(startX + sweepWidth, size.height)
                            )
                        )
                    }
                } else Modifier
            )
            .border(
                width = 1.15.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        c1.copy(alpha = borderGlow),
                        c2.copy(alpha = borderGlow),
                        c3.copy(alpha = borderGlow * 0.8f)
                    )
                ),
                shape = shape
            )
            .padding(
                horizontal = if (compact) 10.dp else 12.dp,
                vertical = if (compact) 5.dp else 7.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = c2,
                modifier = Modifier
                    .size(if (compact) 13.dp else 15.dp)
                    .then(if (animateIconSpin) Modifier.rotate(iconRotation) else Modifier)
            )
        } else {
            PulsingStatusDot(
                color = c2,
                active = true,
                size = if (compact) 6.dp else 7.dp
            )
        }
        Text(
            text = label,
            fontSize = if (compact) 11.sp else 12.sp,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelMedium.copy(
                brush = Brush.horizontalGradient(
                    listOf(
                        if (palette.isDark) Color.White else palette.textPrimary,
                        c2,
                        c1
                    )
                )
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (showWaveDots) {
            TypingWaveDots(
                dotSize = if (compact) 4.dp else 4.8.dp,
                colors = listOf(c2, c1, c3)
            )
        }
    }
}

/**
 * Sleek animated gradient shimmer bar for thin inline loading feedback.
 */
@Composable
fun ShimmerLoadingBar(
    modifier: Modifier = Modifier,
    height: Dp = 3.5.dp
) {
    val palette = LyraThemeTokens.palette
    val transition = rememberInfiniteTransition(label = "shimmer_bar")
    val offset by transition.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bar_offset"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(palette.iconTile.copy(alpha = 0.5f))
            .drawWithContent {
                drawContent()
                val segW = size.width * 0.42f
                val x = offset * size.width - segW * 0.5f
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            palette.accentStart,
                            palette.accentPurple,
                            palette.accentEnd,
                            palette.accentPink,
                            Color.Transparent
                        ),
                        startX = x,
                        endX = x + segW
                    )
                )
            }
    )
}

data class QuickPromptChipSpec(
    val label: String,
    val prompt: String,
    val icon: ImageVector,
    val accentStart: Color,
    val accentEnd: Color,
    val testTag: String
)

/**
 * Colourful animated suggestion chips with staggered spring entrance for Chat empty state.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickPromptChipsRow(
    chips: List<QuickPromptChipSpec>,
    onSelectPrompt: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        chips.forEachIndexed { index, spec ->
            var visible by remember { mutableStateOf(false) }
            LaunchedEffect(spec.label) {
                delay(index * 65L)
                visible = true
            }
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(240)) +
                    scaleIn(initialScale = 0.86f, animationSpec = spring(dampingRatio = 0.65f, stiffness = 420f)) +
                    expandVertically(expandFrom = Alignment.CenterVertically),
                exit = fadeOut(tween(150)) + shrinkVertically()
            ) {
                val palette = LyraThemeTokens.palette
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val pressScale by animateFloatAsState(
                    targetValue = if (pressed) 0.94f else 1f,
                    animationSpec = spring(dampingRatio = 0.6f, stiffness = 520f),
                    label = "quick_chip_scale"
                )
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .scale(pressScale)
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    spec.accentStart.copy(alpha = if (palette.isDark) 0.22f else 0.13f),
                                    spec.accentEnd.copy(alpha = if (palette.isDark) 0.16f else 0.10f)
                                )
                            )
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.horizontalGradient(
                                listOf(
                                    spec.accentStart.copy(alpha = 0.68f),
                                    spec.accentEnd.copy(alpha = 0.58f)
                                )
                            ),
                            shape = RoundedCornerShape(50)
                        )
                        .clickable(
                            interactionSource = interaction,
                            indication = ripple(color = spec.accentEnd.copy(alpha = 0.28f)),
                            role = Role.Button,
                            onClick = { onSelectPrompt(spec.prompt) }
                        )
                        .padding(horizontal = 13.dp, vertical = 9.dp)
                        .testTag(spec.testTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = null,
                        tint = spec.accentEnd,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = spec.label,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (palette.isDark) Color.White else spec.accentStart,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
