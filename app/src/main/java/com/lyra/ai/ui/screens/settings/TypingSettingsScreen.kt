package com.lyra.ai.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.data.TypingSpeed
import com.lyra.ai.core.data.UserPrefs
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.components.ToggleRow
import com.lyra.ai.ui.theme.LyraThemeTokens

@Composable
fun TypingSettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    var packagesInput by remember(state.prefs.realisticTypingPackages) {
        mutableStateOf(state.prefs.realisticTypingPackages)
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Typing",
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back",
            onLeftClick = onBack
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ToggleRow(
                    title = "Editors me insaan jaisi typing",
                    subtitle = "Allowlist apps me ek-ek character natural speed se type hoga. Touch ya STOP se turant rukega.",
                    checked = state.prefs.realisticTypingEnabled,
                    onCheckedChange = viewModel::setRealisticTypingEnabled,
                    icon = Icons.Outlined.Keyboard,
                    testTag = "typing_realistic_toggle"
                )
            }

            item { SectionHeader("TYPING SPEED") }
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TypingSpeed.entries.forEach { speed ->
                                val selected = state.prefs.typingSpeed == speed
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (selected) Brush.horizontalGradient(listOf(palette.accentStart, palette.accentEnd))
                                            else Brush.horizontalGradient(listOf(palette.iconTile, palette.iconTile))
                                        )
                                        .border(1.dp, if (selected) Color.Transparent else palette.outline.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                        .clickable(role = Role.RadioButton) { viewModel.setTypingSpeed(speed) }
                                        .testTag("typing_speed_${speed.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = speed.label,
                                        color = if (selected) Color.White else palette.textPrimary,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                        Text(
                            text = "Current: ${state.prefs.typingSpeed.minDelayMs}–${state.prefs.typingSpeed.maxDelayMs} ms/char (+ space/newline pause)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                }
            }

            item {
                ToggleRow(
                    title = "Coding ke waqt bhi realistic typing",
                    subtitle = "Termux aur Acode me bhi char-by-char typing lagao",
                    checked = state.prefs.realisticTypingForCoding,
                    onCheckedChange = viewModel::setRealisticTypingForCoding,
                    icon = Icons.Outlined.Code,
                    testTag = "typing_coding_toggle"
                )
            }

            item { SectionHeader("EDITOR PACKAGE ALLOWLIST") }
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Is list ke bahar apps me text instantly enter hoga. Comma se separate karo:",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                        OutlinedTextField(
                            value = packagesInput,
                            onValueChange = { packagesInput = it },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth().testTag("typing_packages_input")
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedNeumorphicButton(
                                text = "Save list",
                                onClick = { viewModel.setRealisticTypingPackages(packagesInput) },
                                modifier = Modifier.weight(1f),
                                testTag = "typing_packages_save"
                            )
                            OutlinedNeumorphicButton(
                                text = "Reset default",
                                onClick = {
                                    packagesInput = UserPrefs.DEFAULT_TYPING_PACKAGES
                                    viewModel.setRealisticTypingPackages(UserPrefs.DEFAULT_TYPING_PACKAGES)
                                },
                                testTag = "typing_packages_reset"
                            )
                        }
                    }
                }
            }

            item { SectionHeader("APPROVED APPS (FIRST-TIME GATE)") }
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val approved = state.prefs.typingApprovedPackages
                        Text(
                            text = if (approved.isEmpty()) "Abhi kisi app me typing approve nahi hui hai."
                            else approved.joinToString("\n"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                        if (approved.isNotEmpty()) {
                            OutlinedNeumorphicButton(
                                text = "Clear approved list",
                                onClick = viewModel::clearTypingApprovedPackages,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "typing_clear_approved"
                            )
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}
