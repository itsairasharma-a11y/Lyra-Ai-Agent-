package com.lyra.ai.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lyra.ai.core.tools.impl.ExternalAiApp
import com.lyra.ai.core.tools.impl.ExternalAiLauncher
import com.lyra.ai.ui.components.IconTile
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.PulsingStatusDot
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.theme.LyraThemeTokens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExternalAiSkillsScreen(
    onOpenSkills: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val palette = LyraThemeTokens.palette

    var promptText by remember { mutableStateOf("") }
    var selectedStyle by remember { mutableStateOf("cinematic") }
    var selectedAspect by remember { mutableStateOf("16:9") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf(false) }

    val styleOptions = remember { listOf("cinematic", "anime", "realistic", "drone") }
    val aspectOptions = remember { listOf("16:9", "9:16", "1:1") }

    val installMap = remember(context) {
        ExternalAiApp.entries.associateWith { ExternalAiLauncher.isInstalled(context, it) }
    }

    SettingsSubScreenScaffold(
        title = "External AI Apps",
        statusMessage = statusMessage,
        statusError = statusError,
        onDismissStatus = { statusMessage = null },
        onBack = onBack
    ) {
        item { SectionHeader("QUICK PROMPT HANDOFF") }
        item {
            NeumorphicCard(
                cornerRadius = 18.dp,
                contentPadding = 14.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "ChatGPT, Gemini, ya Flow AI me bhejne ke liye prompt likho. Har launch se pehle clipboard backup automatically save hota hai.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = promptText,
                        onValueChange = { promptText = it },
                        label = { Text("Prompt ya video scene idea") },
                        placeholder = { Text("e.g. Rainy futuristic Mumbai street at night...") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("external_ai_prompt_input")
                    )
                }
            }
        }

        item { SectionHeader("CONNECTED AI APPS") }
        ExternalAiApp.entries.forEach { app ->
            item(key = "ext_app_${app.id}") {
                val installed = installMap[app] == true
                val icon = when (app) {
                    ExternalAiApp.CHATGPT -> Icons.Outlined.SmartToy
                    ExternalAiApp.GEMINI -> Icons.Outlined.AutoAwesome
                    ExternalAiApp.FLOW_AI -> Icons.Outlined.Movie
                }
                NeumorphicCard(
                    cornerRadius = 18.dp,
                    contentPadding = 14.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconTile(icon = icon, selected = installed)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = app.tagline,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = (if (installed) palette.success else palette.cyanGlow).copy(alpha = 0.14f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PulsingStatusDot(
                                        color = if (installed) palette.success else palette.cyanGlow,
                                        active = installed,
                                        size = 7.dp
                                    )
                                    Text(
                                        text = if (installed) "Installed" else "Web",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (installed) palette.success else palette.cyanGlow
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Button(
                                onClick = {
                                    val finalPrompt = if (app == ExternalAiApp.FLOW_AI && promptText.isNotBlank() && promptText.length <= 140) {
                                        ExternalAiLauncher.buildFlowPrompt(
                                            subject = promptText,
                                            style = selectedStyle,
                                            aspectRatio = selectedAspect
                                        )
                                    } else {
                                        promptText
                                    }
                                    val outcome = ExternalAiLauncher.launchWithPrompt(context, app, finalPrompt)
                                    statusError = !outcome.ok
                                    statusMessage = outcome.message
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accentStart,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("external_ai_launch_${app.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (installed) "Open ${app.label}" else "Open Web")
                            }
                        }
                    }
                }
            }
        }

        item { SectionHeader("FLOW AI PROMPT BUILDER") }
        item {
            NeumorphicCard(
                cornerRadius = 18.dp,
                contentPadding = 14.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Style",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        styleOptions.forEach { style ->
                            FilterChip(
                                selected = selectedStyle == style,
                                onClick = { selectedStyle = style },
                                label = { Text(style.replaceFirstChar { it.uppercase() }) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = palette.accentStart.copy(alpha = 0.2f),
                                    selectedLabelColor = palette.accentStart
                                ),
                                modifier = Modifier.testTag("flow_style_$style")
                            )
                        }
                    }
                    Text(
                        text = "Aspect Ratio",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        aspectOptions.forEach { ratio ->
                            FilterChip(
                                selected = selectedAspect == ratio,
                                onClick = { selectedAspect = ratio },
                                label = { Text(ratio) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = palette.cyanGlow.copy(alpha = 0.2f),
                                    selectedLabelColor = palette.cyanGlow
                                ),
                                modifier = Modifier.testTag("flow_aspect_${ratio.replace(':', '_')}")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    OutlinedButton(
                        onClick = {
                            val enhanced = ExternalAiLauncher.buildFlowPrompt(
                                subject = promptText,
                                style = selectedStyle,
                                aspectRatio = selectedAspect
                            )
                            promptText = enhanced
                            val copied = ExternalAiLauncher.copyToClipboard(context, "Flow AI Prompt", enhanced)
                            statusError = false
                            statusMessage = if (copied) {
                                "Cinematic Flow AI prompt ready & clipboard par copy ho gaya!"
                            } else {
                                "Cinematic Flow AI prompt ready hai!"
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("flow_enhance_copy_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Enhance & Copy Flow Prompt")
                    }
                }
            }
        }

        item { SectionHeader("SKILLS CONTROL") }
        item {
            SettingsRowCard(
                title = "Skills & Tool Categories",
                subtitle = "External AI, Productivity aur Device Controls toggles manage karo",
                icon = Icons.Outlined.Extension,
                testTag = "external_ai_open_skills_row",
                onClick = onOpenSkills
            )
        }
    }
}
