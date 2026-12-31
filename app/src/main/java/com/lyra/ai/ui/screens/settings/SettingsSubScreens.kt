package com.lyra.ai.ui.screens.settings

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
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
import com.lyra.ai.ui.components.ThemeCustomizationStudio
import com.lyra.ai.ui.components.ToggleRow
import com.lyra.ai.ui.theme.LyraThemeTokens

@Composable
internal fun SettingsSubScreenScaffold(
    title: String,
    statusMessage: String?,
    statusError: Boolean,
    onDismissStatus: () -> Unit,
    onBack: () -> Unit,
    content: LazyListScope.() -> Unit
) {
    BackHandler { onBack() }
    val palette = LyraThemeTokens.palette
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = title,
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back to Settings",
            onLeftClick = onBack
        )
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!statusMessage.isNullOrBlank()) {
                item(key = "sub_status") {
                    NeumorphicCard(
                        cornerRadius = 16.dp,
                        contentPadding = 12.dp,
                        onClick = onDismissStatus,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (statusError) palette.error else palette.success
                        )
                    }
                }
            }
            content()
            item(key = "sub_bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
fun PersonalSettingsScreen(
    viewModel: SettingsViewModel,
    onOpenVoiceEngine: () -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    var nameInput by remember(state.prefs.userName) { mutableStateOf(state.prefs.userName) }
    var musicAppInput by remember(state.prefs.preferredMusicApp) { mutableStateOf(state.prefs.preferredMusicApp) }

    SettingsSubScreenScaffold(
        title = "Personal & Profile",
        statusMessage = state.statusMessage,
        statusError = state.keyTestOk == false,
        onDismissStatus = viewModel::clearStatus,
        onBack = onBack
    ) {
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(icon = Icons.Outlined.PersonOutline, selected = true)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("Apni Details", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text("LYRA isi naam se baat karegi", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        }
                    }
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
                    Button(
                        onClick = {
                            viewModel.setUserName(nameInput)
                            viewModel.setPreferredMusicApp(musicAppInput)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accentStart, contentColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("settings_personal_save_button")
                    ) {
                        Text("Save Profile", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            SettingsRowCard(
                title = "API Keys & Voice Engine",
                subtitle = if (state.maskedKey != null) "Current key: ${state.maskedKey}" else "API key missing — yahan save karo",
                icon = Icons.Outlined.RecordVoiceOver,
                testTag = "personal_open_voice_engine",
                onClick = onOpenVoiceEngine
            )
        }
    }
}

@Composable
fun AssistantSettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    var personaInput by remember(state.prefs.persona) { mutableStateOf(state.prefs.persona) }

    SettingsSubScreenScaffold(
        title = "Persona & Language",
        statusMessage = state.statusMessage,
        statusError = state.keyTestOk == false,
        onDismissStatus = viewModel::clearStatus,
        onBack = onBack
    ) {
        item { SectionHeader("LANGUAGE") }
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(icon = Icons.Outlined.Translate, selected = true)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("Assistant Language", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text("Text chat aur Live Voice dono par apply hogi", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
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
                                    .clickable { viewModel.setLanguage(lang) }
                                    .testTag("settings_lang_${lang.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = lang.label,
                                    color = if (selected) Color.White else palette.textPrimary,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }
        }
        item { SectionHeader("PERSONA") }
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(icon = Icons.Outlined.AutoAwesome, selected = false)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("LYRA Persona", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text("Tone, attitude aur reply style customize karo", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        }
                    }
                    OutlinedTextField(
                        value = personaInput,
                        onValueChange = { personaInput = it },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth().testTag("settings_persona_input")
                    )
                    Button(
                        onClick = { viewModel.setPersona(personaInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accentStart, contentColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("settings_persona_save_button")
                    ) {
                        Text("Save Persona", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun SkillsSettingsScreen(
    viewModel: SettingsViewModel,
    onOpenSkillEngine: () -> Unit = {},
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    SettingsSubScreenScaffold(
        title = "Skills & Tools",
        statusMessage = state.statusMessage,
        statusError = state.keyTestOk == false,
        onDismissStatus = viewModel::clearStatus,
        onBack = onBack
    ) {
        item { SectionHeader("DYNAMIC SKILL ECOSYSTEM") }
        item {
            SettingsRowCard(
                title = "Open LYRA Skill Engine",
                subtitle = "GitHub discovery, Marketplace, Security Center, Execution Monitor & Studio",
                icon = Icons.Outlined.Extension,
                testTag = "settings_skills_open_engine",
                onClick = onOpenSkillEngine
            )
        }
        item { SectionHeader("LOCAL TOOL CATEGORIES") }
        ToolCategory.entries.filter { it.canDisable }.forEach { cat ->
            item(key = "cat_${cat.name}") {
                val enabled = state.prefs.enabledToolCategories.contains(cat.name)
                val subtitle = when (cat) {
                    ToolCategory.SYSTEM -> "Device status, alarms, open apps"
                    ToolCategory.COMMUNICATION -> "Contacts search, SMS draft, call"
                    ToolCategory.MEMORY -> "remember_fact, forget_fact, list_memories"
                    ToolCategory.TERMUX -> "Run commands via Termux bridge"
                    ToolCategory.EXTERNAL_AI -> "ChatGPT, Gemini, Flow AI, translator & quiz"
                    ToolCategory.PRODUCTIVITY -> "Calendar, todos, expenses, habits, weather & routines"
                    ToolCategory.DEVICE_CONTROLS -> "Flashlight, volume, system panels, clipboard & Maps"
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
    }
}

@Composable
fun DataBackupSettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) viewModel.exportBackup(context, uri) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.importBackup(context, uri) }

    SettingsSubScreenScaffold(
        title = "Backup & Data",
        statusMessage = state.statusMessage,
        statusError = state.keyTestOk == false,
        onDismissStatus = viewModel::clearStatus,
        onBack = onBack
    ) {
        item { SectionHeader("YAADEIN AUR CHATS") }
        item {
            SettingsRowCard(
                title = "Export backup",
                subtitle = "Chats, branches aur Yaadein JSON file me save karo",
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
    }
}

@Composable
fun AdvancedSettingsScreen(
    viewModel: SettingsViewModel,
    onOpenAccessibilitySetup: () -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette

    SettingsSubScreenScaffold(
        title = "Screen & Shell",
        statusMessage = state.statusMessage,
        statusError = state.keyTestOk == false,
        onDismissStatus = viewModel::clearStatus,
        onBack = onBack
    ) {
        if (FeatureFlags.ENABLE_ACCESSIBILITY) {
            item { SectionHeader("SCREEN CONTROL") }
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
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
        }
        item { SectionHeader("SHELL & WORKSPACE SECURITY") }
        if (FeatureFlags.ENABLE_CODING_ASSISTANT) {
            item {
                ToggleRow(
                    title = "Trust workspace commands",
                    subtitle = "~/lyra-workspace/ ke andar read-only aur allowlisted commands auto-approve hongi.",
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
                    subtitle = "Default OFF. ON hone par har command approval aur Action Log se guzregi.",
                    checked = state.prefs.shizukuFreeFormShell,
                    onCheckedChange = viewModel::setShizukuFreeFormShell,
                    icon = Icons.Outlined.Terminal,
                    testTag = "shizuku_free_form_toggle"
                )
            }
        }
    }
}

@Composable
fun AppearanceSettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    SettingsSubScreenScaffold(
        title = "Appearance & Theme",
        statusMessage = state.statusMessage,
        statusError = state.keyTestOk == false,
        onDismissStatus = viewModel::clearStatus,
        onBack = onBack
    ) {
        item {
            ThemeCustomizationStudio(
                themeMode = state.prefs.themeMode,
                accentTheme = state.prefs.accentTheme,
                backgroundStyle = state.prefs.backgroundStyle,
                cornerStyle = state.prefs.cardCornerStyle,
                vividGlowEnabled = state.prefs.vividGlowEnabled,
                onThemeModeChange = viewModel::setThemeMode,
                onAccentThemeChange = viewModel::setAccentTheme,
                onBackgroundStyleChange = viewModel::setBackgroundStyle,
                onCornerStyleChange = viewModel::setCardCornerStyle,
                onVividGlowChange = viewModel::setVividGlowEnabled,
                onResetDefaults = viewModel::resetAppearance
            )
        }
    }
}

@Composable
fun UpdatesSettingsScreen(
    onBack: () -> Unit,
    appUpdatesSection: @Composable () -> Unit
) {
    SettingsSubScreenScaffold(
        title = "App Updates",
        statusMessage = null,
        statusError = false,
        onDismissStatus = {},
        onBack = onBack
    ) {
        item {
            appUpdatesSection()
        }
    }
}
