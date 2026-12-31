package com.lyra.ai.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.RoundedCorner
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.ui.theme.LyraAccentTheme
import com.lyra.ai.ui.theme.LyraBackgroundStyle
import com.lyra.ai.ui.theme.LyraCornerStyle
import com.lyra.ai.ui.theme.LyraThemeTokens
import com.lyra.ai.ui.theme.ThemeMode

@Composable
fun ThemeCustomizationStudio(
    themeMode: ThemeMode,
    accentTheme: LyraAccentTheme,
    backgroundStyle: LyraBackgroundStyle,
    cornerStyle: LyraCornerStyle,
    vividGlowEnabled: Boolean,
    onThemeModeChange: (ThemeMode) -> Unit,
    onAccentThemeChange: (LyraAccentTheme) -> Unit,
    onBackgroundStyleChange: (LyraBackgroundStyle) -> Unit,
    onCornerStyleChange: (LyraCornerStyle) -> Unit,
    onVividGlowChange: (Boolean) -> Unit,
    onResetDefaults: () -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true
) {
    val palette = LyraThemeTokens.palette
    val isModified = themeMode != ThemeMode.DARK ||
        accentTheme != LyraAccentTheme.AURORA ||
        backgroundStyle != LyraBackgroundStyle.AURORA_GLOW ||
        cornerStyle != LyraCornerStyle.ROUNDED ||
        !vividGlowEnabled

    NeumorphicCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = 16.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (showHeader) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(palette.accentStart, palette.accentPurple, palette.accentPink)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Palette,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Theme & Customize",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${accentTheme.label} · ${backgroundStyle.label} · ${cornerStyle.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (isModified) {
                        Row(
                            modifier = Modifier
                                .testTag("reset_appearance_button")
                                .minimumInteractiveComponentSize()
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(role = Role.Button, onClick = onResetDefaults)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.RestartAlt,
                                contentDescription = "Reset theme defaults",
                                tint = palette.cyanGlow,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Reset",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.cyanGlow
                            )
                        }
                    }
                }
            }

            // Live mini-preview card reacting immediately to every option
            ThemeLivePreview()

            // Brightness mode
            StudioSectionLabel(
                icon = Icons.Outlined.DarkMode,
                title = "Display Mode"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeMode.entries.forEach { mode ->
                    val modeIcon = when (mode) {
                        ThemeMode.SYSTEM -> Icons.Outlined.BrightnessAuto
                        ThemeMode.DARK -> Icons.Outlined.DarkMode
                        ThemeMode.LIGHT -> Icons.Outlined.LightMode
                    }
                    StudioOptionPill(
                        label = mode.label,
                        selected = themeMode == mode,
                        icon = modeIcon,
                        testTag = "theme_mode_${mode.name.lowercase()}",
                        onClick = { onThemeModeChange(mode) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 6 vivid gradient color themes in a clean 2x3 grid
            StudioSectionLabel(
                icon = Icons.Outlined.Palette,
                title = "Color Theme"
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LyraAccentTheme.entries.chunked(3).forEach { rowThemes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowThemes.forEach { theme ->
                            AccentThemeTile(
                                theme = theme,
                                isSelected = accentTheme == theme,
                                onClick = { onAccentThemeChange(theme) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Background glow style
            StudioSectionLabel(
                icon = Icons.Outlined.Wallpaper,
                title = "Background Style"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LyraBackgroundStyle.entries.forEach { style ->
                    StudioOptionPill(
                        label = style.label,
                        selected = backgroundStyle == style,
                        testTag = "bg_style_${style.name.lowercase()}",
                        onClick = { onBackgroundStyleChange(style) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Card corner style
            StudioSectionLabel(
                icon = Icons.Outlined.RoundedCorner,
                title = "Card Corners"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LyraCornerStyle.entries.forEach { style ->
                    StudioOptionPill(
                        label = style.label,
                        selected = cornerStyle == style,
                        testTag = "corner_style_${style.name.lowercase()}",
                        onClick = { onCornerStyleChange(style) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Vivid glow toggle
            ToggleRow(
                title = "Vivid Glow & Borders",
                subtitle = "Bright aurora glow, colorful orb halo aur neon card borders",
                checked = vividGlowEnabled,
                onCheckedChange = onVividGlowChange,
                icon = Icons.Outlined.AutoAwesome,
                testTag = "vivid_glow_toggle"
            )

            if (!showHeader && isModified) {
                OutlinedNeumorphicButton(
                    text = "Reset to Default Theme",
                    onClick = onResetDefaults,
                    leadingIcon = Icons.Outlined.RestartAlt,
                    testTag = "reset_appearance_button",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ThemeLivePreview() {
    val palette = LyraThemeTokens.palette
    val cardCorner by animateDpAsState(
        targetValue = palette.cardCornerDp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
        label = "preview_corner"
    )
    val glowAlpha = if (palette.vividGlow) {
        if (palette.isDark) 0.34f else 0.24f
    } else {
        0.10f
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cardCorner))
            .background(
                Brush.linearGradient(
                    colors = listOf(palette.bgTop, palette.bgMid, palette.bgBottom)
                )
            )
            .drawBehind {
                when (palette.bgStyle) {
                    LyraBackgroundStyle.AURORA_GLOW -> {
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(palette.accentPurple.copy(alpha = glowAlpha), Color.Transparent),
                                center = Offset(size.width * 0.85f, size.height * 0.2f),
                                radius = size.width * 0.55f
                            ),
                            center = Offset(size.width * 0.85f, size.height * 0.2f),
                            radius = size.width * 0.55f
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(palette.accentEnd.copy(alpha = glowAlpha * 0.9f), Color.Transparent),
                                center = Offset(size.width * 0.15f, size.height * 0.9f),
                                radius = size.width * 0.5f
                            ),
                            center = Offset(size.width * 0.15f, size.height * 0.9f),
                            radius = size.width * 0.5f
                        )
                    }
                    LyraBackgroundStyle.VIBRANT_MESH -> {
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(palette.accentStart.copy(alpha = glowAlpha * 1.1f), Color.Transparent),
                                center = Offset(size.width * 0.1f, size.height * 0.15f),
                                radius = size.width * 0.52f
                            ),
                            center = Offset(size.width * 0.1f, size.height * 0.15f),
                            radius = size.width * 0.52f
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(palette.accentPink.copy(alpha = glowAlpha * 1.05f), Color.Transparent),
                                center = Offset(size.width * 0.9f, size.height * 0.85f),
                                radius = size.width * 0.55f
                            ),
                            center = Offset(size.width * 0.9f, size.height * 0.85f),
                            radius = size.width * 0.55f
                        )
                    }
                    LyraBackgroundStyle.CLEAN_MINIMAL -> Unit
                }
            }
            .border(
                width = if (palette.vividGlow) 1.3.dp else 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        palette.accentEnd.copy(alpha = if (palette.vividGlow) 0.65f else 0.28f),
                        palette.accentPurple.copy(alpha = if (palette.vividGlow) 0.55f else 0.22f)
                    )
                ),
                shape = RoundedCornerShape(cardCorner)
            )
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .shadow(
                                elevation = if (palette.vividGlow) 10.dp else 2.dp,
                                shape = CircleShape,
                                ambientColor = palette.accentStart,
                                spotColor = palette.accentPurple
                            )
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(Color.White, palette.cyanGlow, palette.accentStart, palette.accentPurple)
                                )
                            )
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "LYRA Live Preview",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = palette.accentTheme.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                listOf(palette.accentStart, palette.accentPurple, palette.accentEnd)
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = palette.accentTheme.label,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape((cardCorner - 6.dp).coerceAtLeast(8.dp)))
                        .background(palette.bubbleAssistant)
                        .border(
                            0.8.dp,
                            palette.outline.copy(alpha = 0.45f),
                            RoundedCornerShape((cardCorner - 6.dp).coerceAtLeast(8.dp))
                        )
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "Namaste! Ready hoon",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape((cardCorner - 6.dp).coerceAtLeast(8.dp)))
                        .background(
                            Brush.horizontalGradient(
                                listOf(palette.accentStart, palette.accentPink)
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "Hi!",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun AccentThemeTile(
    theme: LyraAccentTheme,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LyraThemeTokens.palette
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.03f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 480f),
        label = "swatch_scale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) theme.swatchEnd else palette.outline.copy(alpha = 0.35f),
        label = "swatch_border"
    )
    Column(
        modifier = modifier
            .testTag("accent_theme_${theme.name.lowercase()}")
            .scale(scale)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (isSelected) theme.swatchStart.copy(alpha = if (palette.isDark) 0.22f else 0.14f)
                else palette.iconTile.copy(alpha = 0.65f)
            )
            .border(
                width = if (isSelected) 1.6.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                this.selected = isSelected
                this.contentDescription = "${theme.label} color theme, ${theme.subtitle}"
            }
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .shadow(
                    elevation = if (isSelected) 8.dp else 2.dp,
                    shape = CircleShape,
                    ambientColor = theme.swatchStart,
                    spotColor = theme.swatchMid
                )
                .clip(CircleShape)
                .background(
                    Brush.sweepGradient(
                        listOf(theme.swatchStart, theme.swatchMid, theme.swatchEnd, theme.swatchStart)
                    )
                )
                .border(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.45f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Text(
            text = theme.label,
            style = MaterialTheme.typography.labelMedium,
            color = if (isSelected) palette.textPrimary else palette.textSecondary,
            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StudioSectionLabel(
    icon: ImageVector,
    title: String
) {
    val palette = LyraThemeTokens.palette
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.cyanGlow,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = palette.textPrimary,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun StudioOptionPill(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val palette = LyraThemeTokens.palette
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .testTag(testTag)
            .height(48.dp)
            .clip(shape)
            .background(
                if (selected) {
                    Brush.horizontalGradient(listOf(palette.accentStart, palette.accentPurple))
                } else {
                    Brush.horizontalGradient(listOf(palette.iconTile, palette.iconTile))
                }
            )
            .border(
                width = if (selected) 1.2.dp else 0.8.dp,
                color = if (selected) palette.cyanGlow.copy(alpha = 0.7f) else palette.outline.copy(alpha = 0.35f),
                shape = shape
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 6.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) Color.White else palette.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
            }
            Text(
                text = label,
                color = if (selected) Color.White else palette.textPrimary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
