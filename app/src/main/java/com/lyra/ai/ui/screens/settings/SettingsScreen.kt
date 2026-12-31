package com.lyra.ai.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.config.FeatureFlags
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.ui.components.IconTile
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.theme.LyraThemeTokens

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenMenu: () -> Unit,
    onOpenPersonal: () -> Unit,
    onOpenAssistant: () -> Unit,
    onOpenVoiceEngine: () -> Unit,
    onOpenProviderStudio: () -> Unit,
    onOpenExternalAi: () -> Unit,
    onOpenLiveVoice: () -> Unit,
    onOpenTyping: () -> Unit,
    onOpenAgenticMode: () -> Unit,
    onOpenCoding: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenJournal: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenSkillCenter: () -> Unit,
    onOpenTouchGuard: () -> Unit,
    onOpenDataBackup: () -> Unit,
    onOpenActionLog: () -> Unit,
    onOpenAdvanced: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenUpdates: () -> Unit,
    onReopenOnboarding: () -> Unit,
    hasUpdatesSection: Boolean = false
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    val totalToggleableTools = ToolCategory.entries.count { it.canDisable }
    val enabledToolsCount = ToolCategory.entries.count {
        it.canDisable && state.prefs.enabledToolCategories.contains(it.name)
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Settings",
            leftIcon = Icons.Outlined.Menu,
            leftContentDescription = "Open side menu",
            onLeftClick = onOpenMenu
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.statusMessage != null) {
                item(key = "settings_status") {
                    NeumorphicCard(
                        cornerRadius = 16.dp,
                        contentPadding = 12.dp,
                        onClick = viewModel::clearStatus,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.statusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.keyTestOk == false) palette.error else palette.success
                        )
                    }
                }
            }

            item { SectionHeader("ACCOUNT & PERSONAL") }
            item {
                SettingsRowCard(
                    title = "Personal & Profile",
                    subtitle = state.prefs.userName.ifBlank { "Apna naam set karo" } +
                        if (state.maskedKey != null) " · Key ${state.maskedKey}" else " · Key missing",
                    icon = Icons.Outlined.PersonOutline,
                    testTag = "settings_personal_row",
                    onClick = onOpenPersonal
                )
            }
            item {
                SettingsRowCard(
                    title = "Persona & Language",
                    subtitle = "${state.prefs.language.label} · Tone aur reply style",
                    icon = Icons.Outlined.AutoAwesome,
                    testTag = "settings_assistant_row",
                    onClick = onOpenAssistant
                )
            }

            item { SectionHeader("AI & VOICE") }
            item {
                SettingsRowCard(
                    title = "Voice Engine & API Keys",
                    subtitle = "${state.prefs.activeProvider.label} · Live: ${state.prefs.liveVoiceModelId.removePrefix("gemini-")}",
                    icon = Icons.Outlined.RecordVoiceOver,
                    testTag = "settings_voice_engine_row",
                    onClick = onOpenVoiceEngine
                )
            }
            item {
                SettingsRowCard(
                    title = "Custom Provider Studio",
                    subtitle = "Unlimited third-party AI APIs, adapters, models & playground",
                    icon = Icons.Outlined.Code,
                    testTag = "settings_provider_studio_row",
                    onClick = onOpenProviderStudio
                )
            }
            item {
                SettingsRowCard(
                    title = "External AI Apps",
                    subtitle = "ChatGPT, Gemini & Flow AI prompt handoff panel",
                    icon = Icons.Outlined.SmartToy,
                    testTag = "settings_external_ai_row",
                    onClick = onOpenExternalAi
                )
            }
            if (FeatureFlags.ENABLE_LIVE_VOICE) {
                item {
                    SettingsRowCard(
                        title = "Live Voice",
                        subtitle = "Real-time voice call mode aur voice controls",
                        icon = Icons.Outlined.PhoneInTalk,
                        testTag = "settings_live_voice_row",
                        onClick = onOpenLiveVoice
                    )
                }
            }
            if (FeatureFlags.ENABLE_REALISTIC_TYPING) {
                item {
                    SettingsRowCard(
                        title = "Typing Settings",
                        subtitle = if (state.prefs.realisticTypingEnabled) {
                            "Realistic ON · ${state.prefs.typingSpeed.label}"
                        } else {
                            "Instant typing · Allowlist apps configurable"
                        },
                        icon = Icons.Outlined.Keyboard,
                        testTag = "settings_typing_row",
                        onClick = onOpenTyping
                    )
                }
            }
            if (FeatureFlags.ENABLE_AGENTIC_MODE) {
                item {
                    SettingsRowCard(
                        title = "Agentic Mode",
                        subtitle = "Multi-app tasks, SafetyGate & STOP overlay",
                        icon = Icons.Outlined.AutoMode,
                        testTag = "settings_agentic_row",
                        onClick = onOpenAgenticMode
                    )
                }
            }

            item { SectionHeader("TOOLS & WORKSPACE") }
            if (FeatureFlags.ENABLE_CODING_ASSISTANT) {
                item {
                    SettingsRowCard(
                        title = "Website / Coding",
                        subtitle = "Code workspace, website builder & preview",
                        icon = Icons.Outlined.Code,
                        testTag = "settings_coding_row",
                        onClick = onOpenCoding
                    )
                }
            }
            if (FeatureFlags.ENABLE_BROWSER) {
                item {
                    SettingsRowCard(
                        title = "Browser",
                        subtitle = "In-app web browser & pages",
                        icon = Icons.Outlined.Language,
                        testTag = "settings_browser_row",
                        onClick = onOpenBrowser
                    )
                }
            }
            if (FeatureFlags.ENABLE_JOURNAL) {
                item {
                    SettingsRowCard(
                        title = "Journal",
                        subtitle = "Daily notes, thoughts aur personal diary",
                        icon = Icons.Outlined.Book,
                        testTag = "settings_journal_row",
                        onClick = onOpenJournal
                    )
                }
            }
            if (FeatureFlags.ENABLE_TERMUX) {
                item {
                    SettingsRowCard(
                        title = "Terminal (Termux)",
                        subtitle = "RUN_COMMAND setup, fix cards aur self-test",
                        icon = Icons.Outlined.Terminal,
                        testTag = "settings_terminal",
                        onClick = onOpenTerminal
                    )
                }
            }
            if (FeatureFlags.ENABLE_NOTIFICATIONS_SCREEN) {
                item {
                    SettingsRowCard(
                        title = "Notifications",
                        subtitle = "Reminders aur smart alert controls",
                        icon = Icons.Outlined.Notifications,
                        testTag = "settings_notifications_row",
                        onClick = onOpenNotifications
                    )
                }
            }
            item {
                SettingsRowCard(
                    title = "LYRA Skill Engine",
                    subtitle = "GitHub discovery, ZIP/URL import, security scan & monitor",
                    icon = Icons.Outlined.AutoAwesome,
                    testTag = "settings_skill_center_row",
                    onClick = onOpenSkillCenter
                )
            }
            item {
                SettingsRowCard(
                    title = "Skills & Tool Categories",
                    subtitle = "$enabledToolsCount / $totalToggleableTools local tool categories enabled",
                    icon = Icons.Outlined.Extension,
                    testTag = "settings_skills_row",
                    onClick = onOpenSkills
                )
            }

            item { SectionHeader("PRIVACY & DATA") }
            if (FeatureFlags.ENABLE_TOUCH_GUARD) {
                item {
                    SettingsRowCard(
                        title = "Touch Guard",
                        subtitle = if (state.prefs.touchGuardArmed) {
                            "Armed · Tum paas na ho tab nazar rakhta hai"
                        } else {
                            "Tum paas na ho tab phone pe nazar rakhta hai"
                        },
                        icon = Icons.Outlined.Shield,
                        testTag = "settings_touch_guard",
                        onClick = onOpenTouchGuard
                    )
                }
            }
            item {
                SettingsRowCard(
                    title = "Backup & Data",
                    subtitle = "Chats, branches aur Yaadein export ya import karo",
                    icon = Icons.Outlined.CloudSync,
                    testTag = "settings_data_backup_row",
                    onClick = onOpenDataBackup
                )
            }
            item {
                SettingsRowCard(
                    title = "Action Log",
                    subtitle = "Approved, auto aur cancelled phone actions dekho",
                    icon = Icons.Outlined.History,
                    testTag = "settings_action_log",
                    onClick = onOpenActionLog
                )
            }

            item { SectionHeader("ADVANCED & SYSTEM") }
            if (FeatureFlags.ENABLE_ACCESSIBILITY || FeatureFlags.ENABLE_CODING_ASSISTANT || FeatureFlags.ENABLE_SHIZUKU) {
                item {
                    SettingsRowCard(
                        title = "Screen & Shell",
                        subtitle = "Accessibility setup, Shizuku backend & command safety",
                        icon = Icons.Outlined.TouchApp,
                        testTag = "settings_advanced_row",
                        onClick = onOpenAdvanced
                    )
                }
            }
            item {
                SettingsRowCard(
                    title = "Appearance & Theme",
                    subtitle = "${state.prefs.themeMode.label} · ${state.prefs.accentTheme.label}",
                    icon = Icons.Outlined.Palette,
                    testTag = "settings_appearance_row",
                    onClick = onOpenAppearance
                )
            }
            if (hasUpdatesSection) {
                item {
                    SettingsRowCard(
                        title = "App Updates",
                        subtitle = "Version v${FeatureFlags.APP_VERSION_NAME} · Check & install updates",
                        icon = Icons.Outlined.SystemUpdate,
                        testTag = "settings_updates_row",
                        onClick = onOpenUpdates
                    )
                }
            }
            item {
                SettingsRowCard(
                    title = "Setup Wizard",
                    subtitle = "Onboarding pages 1-6 (Shizuku, Special access, Termux)",
                    icon = Icons.Outlined.Replay,
                    testTag = "settings_reopen_wizard",
                    onClick = { viewModel.reopenSetupWizard(onReopenOnboarding) }
                )
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "LYRA AI · Version ${FeatureFlags.APP_VERSION_NAME} (build ${FeatureFlags.APP_VERSION_CODE})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp)
                )
            }
        }
    }
}

@Composable
internal fun SettingsRowCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String? = null
) {
    val palette = LyraThemeTokens.palette
    NeumorphicCard(
        modifier = Modifier.fillMaxWidth().then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        contentPadding = 14.dp,
        onClick = onClick
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon = icon, selected = false)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = palette.textSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
