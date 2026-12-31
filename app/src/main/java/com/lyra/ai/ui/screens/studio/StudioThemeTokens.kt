package com.lyra.ai.ui.screens.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class StudioPalette(
    val isDark: Boolean,
    val bgDeep: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceGlass: Color,
    val border: Color,
    val violet: Color,
    val iceBlue: Color,
    val mint: Color,
    val amber: Color,
    val coralRed: Color,
    val textPrimary: Color,
    val textSecondary: Color
)

object StudioPaletteTokens {
    val MidnightGlass = StudioPalette(
        isDark = true,
        bgDeep = Color(0xFF080B15),
        surface = Color(0xFF11182A),
        surfaceElevated = Color(0xFF18223C),
        surfaceGlass = Color(0xCC11182A),
        border = Color(0xFF283556),
        violet = Color(0xFF9875FF),
        iceBlue = Color(0xFF75D8FF),
        mint = Color(0xFF4ADE80),
        amber = Color(0xFFFBBF24),
        coralRed = Color(0xFFF87171),
        textPrimary = Color(0xFFF4F7FF),
        textSecondary = Color(0xFF9AA8C7)
    )

    val CleanStudioSlate = StudioPalette(
        isDark = false,
        bgDeep = Color(0xFFF3F6FC),
        surface = Color(0xFFFFFFFF),
        surfaceElevated = Color(0xFFEAF0FA),
        surfaceGlass = Color(0xEEFFFFFF),
        border = Color(0xFFD0DCF0),
        violet = Color(0xFF6B46FF),
        iceBlue = Color(0xFF0284C7),
        mint = Color(0xFF16A34A),
        amber = Color(0xFFD97706),
        coralRed = Color(0xFFDC2626),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF475569)
    )

    fun resolve(useMidnightDark: Boolean): StudioPalette =
        if (useMidnightDark) MidnightGlass else CleanStudioSlate
}

@Composable
fun StudioGlassCard(
    palette: StudioPalette,
    modifier: Modifier = Modifier,
    accentBorder: Color? = null,
    cornerRadius: Dp = 18.dp,
    contentPadding: Dp = 14.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = accentBorder ?: palette.border.copy(alpha = 0.75f)
    Surface(
        modifier = modifier
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = palette.surfaceGlass,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = if (palette.isDark) 0.dp else 1.dp
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun StudioSectionHeader(
    title: String,
    subtitle: String? = null,
    palette: StudioPalette,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.textPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun StudioStatusBadge(
    label: String,
    color: Color,
    palette: StudioPalette,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = if (palette.isDark) 0.18f else 0.12f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StudioMetricCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    palette: StudioPalette,
    modifier: Modifier = Modifier
) {
    StudioGlassCard(
        palette = palette,
        accentBorder = accent.copy(alpha = 0.35f),
        contentPadding = 14.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            fontSize = 11.sp,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StudioActionChip(
    label: String,
    icon: ImageVector? = null,
    selected: Boolean = false,
    accent: Color,
    palette: StudioPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) Brush.horizontalGradient(listOf(palette.violet, palette.iceBlue.copy(alpha = 0.85f)))
                else Brush.horizontalGradient(listOf(palette.surfaceElevated, palette.surfaceElevated))
            )
            .border(
                width = 1.dp,
                color = if (selected) Color.Transparent else accent.copy(alpha = 0.35f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color.White else accent,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) Color.White else palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
