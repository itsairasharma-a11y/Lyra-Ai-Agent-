package com.lyra.ai.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.ui.theme.LyraPalette
import com.lyra.ai.ui.theme.LyraThemeTokens

private sealed interface RichBlock {
    data class TextBlock(val text: String) : RichBlock
    data class CodeBlock(val language: String, val code: String) : RichBlock
}

/**
 * Renders chat text with vibrant theme-aware colours for headings, bold highlights,
 * inline code, fenced code blocks, coloured bullet markers, numbered lists, quotes, and URLs.
 */
@Composable
fun ColorfulRichText(
    text: String,
    isUser: Boolean,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    showStreamingCursor: Boolean = false
) {
    val palette = LyraThemeTokens.palette
    val blocks = remember(text) { splitRichBlocks(text) }

    val cursorAlpha = if (showStreamingCursor) {
        val transition = rememberInfiniteTransition(label = "stream_cursor")
        val a by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.15f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 520, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "cursor_alpha"
        )
        a
    } else 0f

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        blocks.forEachIndexed { idx, block ->
            val isLast = idx == blocks.lastIndex
            when (block) {
                is RichBlock.CodeBlock -> {
                    ColorfulCodeCard(
                        language = block.language,
                        code = block.code,
                        isUser = isUser
                    )
                }
                is RichBlock.TextBlock -> {
                    val lines = remember(block.text) { block.text.split("\n") }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        var bulletIndex = 0
                        lines.forEachIndexed { lineIdx, rawLine ->
                            val isVeryLastLine = isLast && lineIdx == lines.lastIndex
                            val trimmed = rawLine.trimStart()
                            when {
                                trimmed.startsWith("> ") -> {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(IntrinsicSize.Min),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .fillMaxHeight()
                                                .padding(vertical = 2.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(if (isUser) Color.White.copy(alpha = 0.7f) else palette.accentPurple)
                                        )
                                        Text(
                                            text = buildColoredInlineText(
                                                text = trimmed.removePrefix("> "),
                                                palette = palette,
                                                isUser = isUser,
                                                accentIndex = lineIdx,
                                                appendCursorAlpha = if (isVeryLastLine && showStreamingCursor) cursorAlpha else null
                                            ),
                                            style = style.copy(fontStyle = FontStyle.Italic),
                                            color = if (isUser) Color.White.copy(alpha = 0.94f) else palette.textSecondary
                                        )
                                    }
                                }
                                trimmed.startsWith("### ") -> {
                                    Text(
                                        text = buildColoredInlineText(
                                            text = trimmed.removePrefix("### "),
                                            palette = palette,
                                            isUser = isUser,
                                            accentIndex = 2,
                                            appendCursorAlpha = if (isVeryLastLine && showStreamingCursor) cursorAlpha else null
                                        ),
                                        style = style.copy(
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 15.5.sp
                                        ),
                                        color = if (isUser) Color.White else palette.accentPink
                                    )
                                }
                                trimmed.startsWith("## ") -> {
                                    Text(
                                        text = buildColoredInlineText(
                                            text = trimmed.removePrefix("## "),
                                            palette = palette,
                                            isUser = isUser,
                                            accentIndex = 1,
                                            appendCursorAlpha = if (isVeryLastLine && showStreamingCursor) cursorAlpha else null
                                        ),
                                        style = style.copy(
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 16.5.sp,
                                            brush = if (isUser) null else Brush.horizontalGradient(
                                                listOf(palette.accentPurple, palette.accentEnd)
                                            )
                                        ),
                                        color = if (isUser) Color.White else palette.accentPurple
                                    )
                                }
                                trimmed.startsWith("# ") -> {
                                    Text(
                                        text = buildColoredInlineText(
                                            text = trimmed.removePrefix("# "),
                                            palette = palette,
                                            isUser = isUser,
                                            accentIndex = 0,
                                            appendCursorAlpha = if (isVeryLastLine && showStreamingCursor) cursorAlpha else null
                                        ),
                                        style = style.copy(
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 17.5.sp,
                                            brush = if (isUser) null else Brush.horizontalGradient(
                                                listOf(palette.accentEnd, palette.accentPink)
                                            )
                                        ),
                                        color = if (isUser) Color.White else palette.accentEnd
                                    )
                                }
                                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                                    val content = trimmed.drop(2)
                                    val markerColor = bulletColor(palette, bulletIndex++, isUser)
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        Text(
                                            text = "●",
                                            color = markerColor,
                                            fontSize = 9.sp,
                                            modifier = Modifier.padding(top = 5.dp)
                                        )
                                        Text(
                                            text = buildColoredInlineText(
                                                text = content,
                                                palette = palette,
                                                isUser = isUser,
                                                accentIndex = bulletIndex,
                                                appendCursorAlpha = if (isVeryLastLine && showStreamingCursor) cursorAlpha else null
                                            ),
                                            style = style,
                                            color = if (isUser) Color.White else palette.textPrimary
                                        )
                                    }
                                }
                                else -> {
                                    val numbered = NUMBERED_LIST_REGEX.matchEntire(trimmed)
                                    if (numbered != null) {
                                        val num = numbered.groupValues[1]
                                        val rest = numbered.groupValues[2]
                                        val idxColor = bulletColor(palette, (num.toIntOrNull() ?: 1) - 1, isUser)
                                        Row(
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "$num.",
                                                color = idxColor,
                                                style = style.copy(fontWeight = FontWeight.ExtraBold)
                                            )
                                            Text(
                                                text = buildColoredInlineText(
                                                    text = rest,
                                                    palette = palette,
                                                    isUser = isUser,
                                                    accentIndex = lineIdx,
                                                    appendCursorAlpha = if (isVeryLastLine && showStreamingCursor) cursorAlpha else null
                                                ),
                                                style = style,
                                                color = if (isUser) Color.White else palette.textPrimary
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = buildColoredInlineText(
                                                text = rawLine,
                                                palette = palette,
                                                isUser = isUser,
                                                accentIndex = lineIdx,
                                                appendCursorAlpha = if (isVeryLastLine && showStreamingCursor) cursorAlpha else null
                                            ),
                                            style = style,
                                            color = if (isUser) Color.White else palette.textPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorfulCodeCard(
    language: String,
    code: String,
    isUser: Boolean
) {
    val palette = LyraThemeTokens.palette
    val cardBg = if (isUser) Color.Black.copy(alpha = 0.28f)
    else if (palette.isDark) Color(0xFF0A1022).copy(alpha = 0.9f)
    else palette.insetCircle.copy(alpha = 0.85f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cardBg)
            .border(
                width = 1.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        palette.accentPurple.copy(alpha = 0.55f),
                        palette.accentEnd.copy(alpha = 0.45f)
                    )
                ),
                shape = RoundedCornerShape(12.dp)
            )
    ) {
        if (language.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.accentPurple.copy(alpha = if (palette.isDark) 0.22f else 0.14f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = language.uppercase(),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp,
                    color = if (isUser) Color.White else palette.cyanGlow
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = code.trimEnd('\n'),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = if (isUser) Color(0xFFE7FFF5) else palette.accentMint
            )
        }
    }
}

private fun bulletColor(palette: LyraPalette, index: Int, isUser: Boolean): Color {
    if (isUser) return Color(0xFFFFF1A8)
    val ring = listOf(
        palette.accentEnd,
        palette.accentPink,
        palette.accentMint,
        palette.accentPurple,
        palette.accentOrange
    )
    return ring[Math.floorMod(index, ring.size)]
}

private fun splitRichBlocks(input: String): List<RichBlock> {
    if (!input.contains("```")) return listOf(RichBlock.TextBlock(input))
    val result = mutableListOf<RichBlock>()
    val regex = Regex("```([a-zA-Z0-9_+-]*)\\n?([\\s\\S]*?)```")
    var cursor = 0
    for (match in regex.findAll(input)) {
        if (match.range.first > cursor) {
            val plain = input.substring(cursor, match.range.first).trim('\n')
            if (plain.isNotEmpty()) result.add(RichBlock.TextBlock(plain))
        }
        result.add(
            RichBlock.CodeBlock(
                language = match.groupValues[1].trim(),
                code = match.groupValues[2]
            )
        )
        cursor = match.range.last + 1
    }
    if (cursor < input.length) {
        val tail = input.substring(cursor).trim('\n')
        if (tail.isNotEmpty()) result.add(RichBlock.TextBlock(tail))
    }
    return result.ifEmpty { listOf(RichBlock.TextBlock(input)) }
}

private val NUMBERED_LIST_REGEX = Regex("^(\\d+)\\.\\s+(.*)$")
private val INLINE_TOKEN_REGEX = Regex("(\\*\\*[^*]+\\*\\*|`[^`]+`|\\*[^*\\n]+\\*|https?://\\S+)")

private fun buildColoredInlineText(
    text: String,
    palette: LyraPalette,
    isUser: Boolean,
    accentIndex: Int,
    appendCursorAlpha: Float? = null
): AnnotatedString = buildAnnotatedString {
    val boldColors = if (isUser) {
        listOf(Color(0xFFFFF3B0), Color(0xFFD5FAFF))
    } else {
        listOf(palette.cyanGlow, palette.accentPink, palette.accentOrange, palette.accentMint)
    }
    val codeBg = if (isUser) Color.Black.copy(alpha = 0.25f)
    else palette.accentPurple.copy(alpha = if (palette.isDark) 0.24f else 0.12f)
    val codeFg = if (isUser) Color(0xFFE0FFF2) else palette.accentMint
    val italicFg = if (isUser) Color.White.copy(alpha = 0.9f) else palette.accentPink
    val linkFg = if (isUser) Color(0xFFFFF3B0) else palette.cyanGlow

    var cursor = 0
    var boldHit = accentIndex
    for (match in INLINE_TOKEN_REGEX.findAll(text)) {
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }
        val token = match.value
        when {
            token.startsWith("**") && token.endsWith("**") && token.length > 4 -> {
                val color = boldColors[Math.floorMod(boldHit++, boldColors.size)]
                withStyle(SpanStyle(color = color, fontWeight = FontWeight.ExtraBold)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            token.startsWith("`") && token.endsWith("`") && token.length > 2 -> {
                withStyle(
                    SpanStyle(
                        color = codeFg,
                        background = codeBg,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp
                    )
                ) {
                    append(" ${token.substring(1, token.length - 1)} ")
                }
            }
            token.startsWith("*") && token.endsWith("*") && token.length > 2 -> {
                withStyle(SpanStyle(color = italicFg, fontStyle = FontStyle.Italic)) {
                    append(token.substring(1, token.length - 1))
                }
            }
            token.startsWith("http://") || token.startsWith("https://") -> {
                withStyle(
                    SpanStyle(
                        color = linkFg,
                        textDecoration = TextDecoration.Underline,
                        fontWeight = FontWeight.SemiBold
                    )
                ) {
                    append(token)
                }
            }
            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
    if (appendCursorAlpha != null) {
        withStyle(
            SpanStyle(
                color = palette.accentEnd.copy(alpha = appendCursorAlpha),
                fontWeight = FontWeight.ExtraBold
            )
        ) {
            append(" ▍")
        }
    }
}
