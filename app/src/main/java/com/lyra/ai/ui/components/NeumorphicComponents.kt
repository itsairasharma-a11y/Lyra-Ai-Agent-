package com.lyra.ai.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.ui.theme.LyraBackgroundStyle
import com.lyra.ai.ui.theme.LyraThemeTokens

@Composable
fun LyraBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LyraThemeTokens.palette
    val glowScale = if (palette.vividGlow) 1.35f else 0.55f
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(palette.bgTop, palette.bgMid, palette.bgBottom),
                    start = Offset(0f, 0f),
                    end = Offset(1000f, 2200f)
                )
            )
            .drawBehind {
                when (palette.bgStyle) {
                    LyraBackgroundStyle.AURORA_GLOW -> {
                        val a1 = ((if (palette.isDark) 0.24f else 0.16f) * glowScale).coerceAtMost(0.42f)
                        val a2 = ((if (palette.isDark) 0.20f else 0.14f) * glowScale).coerceAtMost(0.36f)
                        val a3 = ((if (palette.isDark) 0.14f else 0.10f) * glowScale).coerceAtMost(0.28f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(palette.accentPurple.copy(alpha = a1), Color.Transparent),
                                center = Offset(size.width * 0.90f, size.height * 0.08f),
                                radius = size.width * 0.90f
                            ),
                            center = Offset(size.width * 0.90f, size.height * 0.08f),
                            radius = size.width * 0.90f
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(palette.accentEnd.copy(alpha = a2), Color.Transparent),
                                center = Offset(size.width * 0.10f, size.height * 0.86f),
                                radius = size.width * 0.88f
                            ),
                            center = Offset(size.width * 0.10f, size.height * 0.86f),
                            radius = size.width * 0.88f
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(palette.accentPink.copy(alpha = a3), Color.Transparent),
                                center = Offset(size.width * 0.55f, size.height * 0.45f),
                                radius = size.width * 0.72f
                            ),
                            center = Offset(size.width * 0.55f, size.height * 0.45f),
                            radius = size.width * 0.72f
                        )
                    }
                    LyraBackgroundStyle.VIBRANT_MESH -> {
                        val a1 = ((if (palette.isDark) 0.30f else 0.22f) * glowScale).coerceAtMost(0.50f)
                        val a2 = ((if (palette.isDark) 0.26f else 0.19f) * glowScale).coerceAtMost(0.44f)
                        val a3 = ((if (palette.isDark) 0.24f else 0.17f) * glowScale).coerceAtMost(0.40f)
                        val a4 = ((if (palette.isDark) 0.22f else 0.15f) * glowScale).coerceAtMost(0.38f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(palette.accentStart.copy(alpha = a1), Color.Transparent),
                                center = Offset(size.width * 0.08f, size.height * 0.08f),
                                radius = size.width * 0.85f
                            ),
                            center = Offset(size.width * 0.08f, size.height * 0.08f),
                            radius = size.width * 0.85f
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(palette.accentPurple.copy(alpha = a2), Color.Transparent),
                                center = Offset(size.width * 0.94f, size.height * 0.22f),
                                radius = size.width * 0.88f
                            ),
                            center = Offset(size.width * 0.94f, size.height * 0.22f),
                            radius = size.width * 0.88f
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(palette.accentPink.copy(alpha = a3), Color.Transparent),
                                center = Offset(size.width * 0.88f, size.height * 0.86f),
                                radius = size.width * 0.85f
                            ),
                            center = Offset(size.width * 0.88f, size.height * 0.86f),
                            radius = size.width * 0.85f
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(palette.accentEnd.copy(alpha = a4), Color.Transparent),
                                center = Offset(size.width * 0.12f, size.height * 0.72f),
                                radius = size.width * 0.82f
                            ),
                            center = Offset(size.width * 0.12f, size.height * 0.72f),
                            radius = size.width * 0.82f
                        )
                    }
                    LyraBackgroundStyle.CLEAN_MINIMAL -> {
                        val subtle = if (palette.vividGlow) 0.08f else 0.04f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(palette.accentStart.copy(alpha = subtle), Color.Transparent),
                                center = Offset(size.width * 0.85f, size.height * 0.10f),
                                radius = size.width * 0.75f
                            ),
                            center = Offset(size.width * 0.85f, size.height * 0.10f),
                            radius = size.width * 0.75f
                        )
                    }
                }
            },
        content = content
    )
}

@Composable
fun NeumorphicCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp? = null,
    contentPadding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LyraThemeTokens.palette
    val effectiveCorner = cornerRadius ?: palette.cardCornerDp
    val shape = RoundedCornerShape(effectiveCorner)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.978f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
        label = "card_press_scale"
    )
    val glowAlpha = if (palette.vividGlow) {
        if (palette.isDark) 0.24f else 0.14f
    } else {
        if (palette.isDark) 0.08f else 0.05f
    }
    val borderWidth = if (palette.vividGlow) 1.2.dp else 0.9.dp
    val borderAlphaStart = if (palette.vividGlow) (if (palette.isDark) 0.56f else 0.42f) else (if (palette.isDark) 0.24f else 0.18f)
    val borderAlphaEnd = if (palette.vividGlow) (if (palette.isDark) 0.44f else 0.30f) else (if (palette.isDark) 0.16f else 0.12f)

    val baseModifier = modifier
        .scale(scale)
        .drawBehind {
            val radiusPx = effectiveCorner.toPx()
            drawRoundRect(
                color = palette.cardShadow.copy(alpha = if (palette.isDark) 0.62f else 0.36f),
                topLeft = Offset(3.dp.toPx(), 5.dp.toPx()),
                size = size,
                cornerRadius = CornerRadius(radiusPx, radiusPx)
            )
            drawRoundRect(
                color = palette.accentStart.copy(alpha = glowAlpha),
                topLeft = Offset((-1.5f).dp.toPx(), (-1.5f).dp.toPx()),
                size = size,
                cornerRadius = CornerRadius(radiusPx, radiusPx)
            )
        }
        .clip(shape)
        .background(
            Brush.verticalGradient(
                colors = listOf(
                    palette.cardSurface,
                    if (palette.isDark) palette.cardSurface.copy(alpha = 0.94f) else palette.cardSurface
                )
            )
        )
        .border(
            width = borderWidth,
            brush = Brush.linearGradient(
                colors = listOf(
                    palette.accentEnd.copy(alpha = borderAlphaStart),
                    palette.accentPurple.copy(alpha = borderAlphaEnd),
                    palette.accentPink.copy(alpha = if (palette.vividGlow) borderAlphaEnd * 0.85f else 0f)
                )
            ),
            shape = shape
        )

    val clickModifier = if (onClick != null) {
        baseModifier.clickable(
            interactionSource = interactionSource,
            indication = ripple(color = palette.accentEnd.copy(alpha = 0.28f)),
            role = Role.Button,
            onClick = onClick
        )
    } else {
        baseModifier
    }

    Box(
        modifier = clickModifier.padding(contentPadding),
        content = content
    )
}

@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    testTag: String? = null
) {
    val palette = LyraThemeTokens.palette
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 550f),
        label = "icon_btn_scale"
    )
    Box(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .scale(scale)
            .size(48.dp)
            .shadow(
                elevation = if (palette.isDark) 7.dp else 5.dp,
                shape = CircleShape,
                ambientColor = palette.accentStart.copy(alpha = 0.35f),
                spotColor = palette.accentPurple.copy(alpha = 0.3f)
            )
            .clip(CircleShape)
            .background(palette.cardSurface)
            .border(
                width = 1.2.dp,
                brush = Brush.linearGradient(
                    listOf(
                        palette.accentEnd.copy(alpha = if (palette.isDark) 0.55f else 0.4f),
                        palette.accentPurple.copy(alpha = if (palette.isDark) 0.45f else 0.3f)
                    )
                ),
                shape = CircleShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = palette.accentEnd.copy(alpha = 0.32f)),
                role = Role.Button,
                onClick = onClick
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint ?: palette.cyanGlow,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    testTag: String? = null
) {
    val palette = LyraThemeTokens.palette
    val shape = RoundedCornerShape(18.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 520f),
        label = "grad_btn_scale"
    )
    val bgBrush = if (enabled) {
        Brush.horizontalGradient(listOf(palette.accentStart, palette.accentPurple, palette.accentEnd))
    } else {
        Brush.horizontalGradient(
            listOf(
                palette.iconTile.copy(alpha = 0.8f),
                palette.iconTile.copy(alpha = 0.8f)
            )
        )
    }

    Box(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .scale(scale)
            .height(52.dp)
            .shadow(
                elevation = if (enabled) 12.dp else 0.dp,
                shape = shape,
                ambientColor = palette.accentPurple.copy(alpha = 0.5f),
                spotColor = palette.accentEnd.copy(alpha = 0.55f)
            )
            .clip(shape)
            .background(bgBrush)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.35f)),
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (enabled) Color.White else palette.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                color = if (enabled) Color.White else palette.textSecondary.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun OutlinedNeumorphicButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
    testTag: String? = null
) {
    val palette = LyraThemeTokens.palette
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .height(50.dp)
            .clip(shape)
            .background(palette.cardSurface.copy(alpha = 0.85f))
            .border(
                width = 1.2.dp,
                color = if (enabled) palette.accentStart.copy(alpha = 0.65f) else palette.outline,
                shape = shape
            )
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = palette.accentStart.copy(alpha = 0.2f)),
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (enabled) palette.accentEnd else palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) palette.textPrimary else palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun YellowBadge(
    text: String,
    modifier: Modifier = Modifier
) {
    val palette = LyraThemeTokens.palette
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(palette.yellowBadge)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = palette.yellowText,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.4.sp,
            maxLines = 1
        )
    }
}

@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier
) {
    val palette = LyraThemeTokens.palette
    Row(
        modifier = modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 4.dp, height = 14.dp)
                .clip(RoundedCornerShape(50))
                .background(Brush.verticalGradient(listOf(palette.accentEnd, palette.accentPurple)))
        )
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.2.sp
            ),
            color = palette.cyanGlow
        )
    }
}

@Composable
fun LyraTopBar(
    title: String,
    leftIcon: ImageVector,
    leftContentDescription: String,
    onLeftClick: () -> Unit,
    modifier: Modifier = Modifier,
    rightContent: (@Composable RowScope.() -> Unit)? = null
) {
    val palette = LyraThemeTokens.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RoundIconButton(
            icon = leftIcon,
            contentDescription = leftContentDescription,
            onClick = onLeftClick,
            testTag = "topbar_left_button"
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.ExtraBold,
                brush = Brush.horizontalGradient(
                    listOf(palette.textPrimary, palette.cyanGlow)
                )
            ),
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (rightContent != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = rightContent
            )
        }
    }
}

@Composable
fun IconTile(
    icon: ImageVector,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    tint: Color? = null
) {
    val palette = LyraThemeTokens.palette
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(if (selected) Color.White else palette.iconTile),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = when {
                selected -> palette.accentStart
                tint != null -> tint
                else -> palette.accentEnd
            },
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
fun SelectableRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    testTag: String? = null
) {
    val palette = LyraThemeTokens.palette
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .fillMaxWidth()
            .shadow(
                elevation = if (selected) 10.dp else 4.dp,
                shape = shape,
                ambientColor = if (selected) palette.accentStart.copy(alpha = 0.55f) else palette.cardShadow,
                spotColor = if (selected) palette.accentStart.copy(alpha = 0.6f) else palette.cardShadow
            )
            .clip(shape)
            .background(
                if (selected) {
                    Brush.horizontalGradient(listOf(palette.accentStart, palette.accentPurple, palette.accentEnd))
                } else {
                    Brush.horizontalGradient(listOf(palette.cardSurface, palette.cardSurface))
                }
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) Color.White.copy(alpha = 0.45f) else palette.accentEnd.copy(alpha = if (palette.isDark) 0.25f else 0.3f),
                shape = shape
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = if (selected) Color.White.copy(alpha = 0.3f) else palette.accentStart.copy(alpha = 0.2f)),
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconTile(icon = icon, selected = selected)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (selected) Color.White else palette.textPrimary
                    )
                    if (badgeText != null) {
                        YellowBadge(text = badgeText)
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected) Color.White.copy(alpha = 0.88f) else palette.textSecondary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = palette.accentStart,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(palette.insetCircle)
                        .drawBehind {
                            drawCircle(
                                color = palette.outline.copy(alpha = 0.55f),
                                style = Stroke(width = 1.dp.toPx())
                            )
                        }
                )
            }
        }
    }
}

@Composable
fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    testTag: String? = null
) {
    val palette = LyraThemeTokens.palette
    val trackColor by animateColorAsState(
        targetValue = if (checked) palette.accentStart else palette.insetCircle,
        label = "toggle_track"
    )
    val knobOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 500f),
        label = "toggle_knob"
    )

    NeumorphicCard(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .fillMaxWidth(),
        contentPadding = 14.dp,
        onClick = { onCheckedChange(!checked) }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                IconTile(icon = icon, selected = false)
                Spacer(modifier = Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .width(50.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(50))
                    .background(trackColor)
                    .border(1.dp, palette.outline.copy(alpha = 0.4f), RoundedCornerShape(50)),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .offset(x = knobOffset)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (checked) Color.White else palette.textSecondary.copy(alpha = 0.55f))
                )
            }
        }
    }
}
