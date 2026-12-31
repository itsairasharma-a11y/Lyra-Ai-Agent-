package com.lyra.ai.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.config.FeatureFlags
import com.lyra.ai.core.data.LyraLanguage
import com.lyra.ai.core.data.ScreenBackend
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.ui.components.IconTile
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.components.ToggleRow
import com.lyra.ai.ui.theme.LyraThemeTokens
import com.lyra.ai.ui.theme.ThemeMode

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenMenu: () -> Unit,
    onOpenVoiceEngine: () -> Unit,
    onOpenActionLog: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenTouchGuard: () -> Unit,
    onOpenTyping: () -> Unit,
    onOpenAgenticMode: () -> Unit,
    onOpenAccessibilitySetup: () -> Unit,
    onReopenOnboarding: () -> Unit,
    appUpdatesSection: (@Composable () -> Unit)? = null
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    val context = LocalContext.current

    var showNameDialog by remember { mutableStateOf(false) }
    var showPersonaDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) viewModel.exportBackup(context, uri) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.importBackup(context, uri) }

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
                item {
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

            item { SectionHeader("ACCOUNT") }
            item {
                SettingsRowCard(
                    title = "Personal",
                    subtitle = state.prefs.userName.ifBlank { "Apna naam set karo" } +
                        (if (state.prefs.preferredMusicApp.isNotBlank()) " · Music: ${state.prefs.preferredMusicApp}" else "") +
                        if (state.maskedKey != null) " · Key ${state.maskedKey}" else " · Key missing",
                    icon = Icons.Outlined.PersonOutline,
                    testTag = "settings_personal_row",
                    onClick = { showNameDialog = true }
                )
            }

            item { SectionHeader("ASSISTANT") }
            item {
                SettingsRowCard(
                    title = "LYRA persona",
                    subtitle = "Tone aur behavior customize karo",
                    icon = Icons.Outlined.AutoAwesome,
                    onClick = { showPersonaDialog = true }
                )
            }
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconTile(icon = Icons.Outlined.Translate, selected = false)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("Language", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text("Text aur live voice dono ki language", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LyraLanguage.entries.forEach { lang ->
                                val selected = state.prefs.language == lang
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (selected) palette.accentStart else palette.iconTile)
                                        .clickable { viewModel.setLanguage(lang) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(lang.label, color = if (selected) Color.White else palette.textPrimary, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
            item {
                SettingsRowCard(
                    title = "Voice engine",
                    subtitle = "${state.prefs.activeProvider.label} · Live: ${state.prefs.liveVoiceModelId.removePrefix("gemini-")}",
                    icon = Icons.Outlined.RecordVoiceOver,
                    testTag = "settings_voice_engine_row",
                    onClick = onOpenVoiceEngine
                )
            }
            if (FeatureFlags.ENABLE_REALISTIC_TYPING) {
                item {
                    SettingsRowCard(
                        title = "Typing",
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
                        subtitle = "Multi-app tasks, SafetyGate har step par & STOP overlay",
                        icon = Icons.Outlined.AutoMode,
                        testTag = "settings_agentic_row",
                        onClick = onOpenAgenticMode
                    )
                }
            }

            // Skills / Tool category toggles
            item { SectionHeader("SKILLS (LOCAL TOOL CATEGORIES)") }
            ToolCategory.entries.filter { it.canDisable }.forEach { cat ->
                item(key = "cat_${cat.name}") {
                    val enabled = state.prefs.enabledToolCategories.contains(cat.name)
                    val subtitle = when (cat) {
                        ToolCategory.SYSTEM -> "Device status, alarms, open apps"
                        ToolCategory.COMMUNICATION -> "Contacts search, SMS draft, call"
                        ToolCategory.MEMORY -> "remember_fact, forget_fact, list_memories"
                        ToolCategory.TERMUX -> "Run commands via Termux bridge"
                        else -> "Always on"
                    }
                    ToggleRow(
                        title = cat.label,
                        subtitle = subtitle,
                        checked = enabled,
                        onCheckedChange = { viewModel.setToolCategoryEnabled(cat.name, it) },
                        icon = Icons.Outlined.Extension,
                        testTag = "tool_cat_toggle_${cat.name.lowercase()}"
                    )
                }
            }

            item { SectionHeader("YAADEIN AUR DATA") }
            item {
                SettingsRowCard(
                    title = "Export backup",
                    subtitle = "Chats aur Yaadein JSON file me save karo",
                    icon = Icons.Outlined.CloudUpload,
                    testTag = "settings_export_backup",
                    onClick = { exportLauncher.launch("lyra-backup.json") }
                )
            }
            item {
                SettingsRowCard(
                    title = "Import backup",
                    subtitle = "Pehle export ki hui JSON file restore karo",
                    icon = Icons.Outlined.CloudDownload,
                    testTag = "settings_import_backup",
                    onClick = { importLauncher.launch(arrayOf("application/json")) }
                )
            }

            if (FeatureFlags.ENABLE_TOUCH_GUARD) {
                item { SectionHeader("PRIVACY") }
                item {
                    SettingsRowCard(
                        title = "Touch Guard",
                        subtitle = if (state.prefs.touchGuardArmed) "Armed · Tum paas na ho tab nazar rakhta hai" else "Tum paas na ho tab phone pe nazar rakhta hai",
                        icon = Icons.Outlined.Shield,
                        testTag = "settings_touch_guard",
                        onClick = onOpenTouchGuard
                    )
                }
            }

            if (FeatureFlags.ENABLE_ACCESSIBILITY) {
                item { SectionHeader("ADVANCED") }
                item {
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconTile(icon = Icons.Outlined.TouchApp, selected = false)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Screen control backend", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                    Text("Shizuku fallback jab Accessibility off ho", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ScreenBackend.entries.forEach { backend ->
                                    val selected = state.prefs.screenBackend == backend
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("screen_backend_${backend.name.lowercase()}")
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (selected) palette.accentStart else palette.iconTile)
                                            .clickable { viewModel.setScreenBackend(backend) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val shortLabel = when (backend) {
                                            ScreenBackend.AUTO -> "Auto"
                                            ScreenBackend.ACCESSIBILITY -> "Accessibility"
                                            ScreenBackend.SHIZUKU -> "Shizuku"
                                        }
                                        Text(
                                            text = shortLabel,
                                            color = if (selected) Color.White else palette.textPrimary,
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    SettingsRowCard(
                        title = "Accessibility Setup",
                        subtitle = "Screen reading, touch control aur Android 13+ restricted settings help",
                        icon = Icons.Outlined.AccessibilityNew,
                        testTag = "settings_accessibility_row",
                        onClick = onOpenAccessibilitySetup
                    )
                }
                if (FeatureFlags.ENABLE_CODING_ASSISTANT) {
                    item {
                        ToggleRow(
                            title = "Trust workspace commands",
                            subtitle = "~/lyra-workspace/ ke andar read-only aur allowlisted commands auto-approve hongi. Blocked commands hamesha refused rahengi.",
                            checked = state.prefs.trustWorkspaceCommands,
                            onCheckedChange = viewModel::setTrustWorkspaceCommands,
                            icon = Icons.Outlined.Code,
                            testTag = "trust_workspace_commands_toggle"
                        )
                    }
                }
                if (FeatureFlags.ENABLE_SHIZUKU) {
                    item {
                        ToggleRow(
                            title = "Free-form Shizuku shell",
                            subtitle = "Default OFF. ON hone par har command approval aur Action Log se guzregi; rm, pm uninstall/clear, reboot aur settings put global blocked rahenge.",
                            checked = state.prefs.shizukuFreeFormShell,
                            onCheckedChange = viewModel::setShizukuFreeFormShell,
                            icon = Icons.Outlined.Terminal,
                            testTag = "shizuku_free_form_toggle"
                        )
                    }
                }
            }

            item { SectionHeader("SYSTEM") }
            if (appUpdatesSection != null) {
                item { appUpdatesSection() }
            }
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconTile(icon = Icons.Outlined.Palette, selected = false)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("Theme", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text("Dark navy, Light blue, ya System", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                val selected = state.prefs.themeMode == mode
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("theme_mode_${mode.name.lowercase()}")
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (selected) palette.accentStart else palette.iconTile)
                                        .clickable { viewModel.setThemeMode(mode) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(mode.label, color = if (selected) Color.White else palette.textPrimary, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
            item {
                SettingsRowCard(
                    title = "Action log",
                    subtitle = "Approved, auto aur cancelled phone actions dekho",
                    icon = Icons.Outlined.History,
                    testTag = "settings_action_log",
                    onClick = onOpenActionLog
                )
            }
            item {
                SettingsRowCard(
                    title = "Terminal (Termux)",
                    subtitle = "RUN_COMMAND setup, fix cards aur self-test",
                    icon = Icons.Outlined.Terminal,
                    testTag = "settings_terminal",
                    onClick = onOpenTerminal
                )
            }
            item {
                SettingsRowCard(
                    title = "Reopen setup wizard",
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

    if (showNameDialog) {
        var nameInput by remember(state.prefs.userName) { mutableStateOf(state.prefs.userName) }
        var musicAppInput by remember(state.prefs.preferredMusicApp) { mutableStateOf(state.prefs.preferredMusicApp) }
        AlertDialog(
            onDismissRequest = { showNameDialog = false },
            containerColor = palette.cardSurface,
            title = { Text("Personal settings", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Naam") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("settings_name_input")
                    )
                    OutlinedTextField(
                        value = musicAppInput,
                        onValueChange = { musicAppInput = it },
                        label = { Text("Preferred music app package (optional)") },
                        placeholder = { Text("e.g. com.spotify.music") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("settings_music_app_input")
                    )
                }
            },
            dismissButton = { TextButton(onClick = { showNameDialog = false }) { Text("Cancel", color = palette.textSecondary) } },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setUserName(nameInput)
                    viewModel.setPreferredMusicApp(musicAppInput)
                    showNameDialog = false
                }) {
                    Text("Save", color = palette.accentEnd, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showPersonaDialog) {
        var personaInput by remember { mutableStateOf(state.prefs.persona) }
        AlertDialog(
            onDismissRequest = { showPersonaDialog = false },
            containerColor = palette.cardSurface,
            title = { Text("LYRA Persona", color = palette.textPrimary) },
            text = {
                OutlinedTextField(value = personaInput, onValueChange = { personaInput = it }, minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
            },
            dismissButton = { TextButton(onClick = { showPersonaDialog = false }) { Text("Cancel", color = palette.textSecondary) } },
            confirmButton = {
                TextButton(onClick = { viewModel.setPersona(personaInput); showPersonaDialog = false }) {
                    Text("Save", color = palette.accentEnd, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun SettingsRowCard(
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
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(22.dp))
        }
    }
}
