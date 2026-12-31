package com.lyra.ai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyra.ai.core.config.FeatureFlags
import com.lyra.ai.core.data.db.ChatSessionEntity
import com.lyra.ai.ui.theme.LyraThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LyraRoute(val route: String) {
    SPLASH("splash"),
    ONBOARDING("onboarding"),
    HOME("home"),
    SCAN("scan"),
    YAADEIN("yaadein"),
    CHAT("chat"),
    CALLING("calling"),
    JOURNAL("journal"),
    BROWSER("browser"),
    NOTIFICATIONS("notifications"),
    TOUCH_GUARD("touch_guard"),
    TERMINAL("terminal"),
    SETTINGS("settings"),
    VOICE_ENGINE("voice_engine"),
    ACTION_LOG("action_log"),
    ACCESSIBILITY_SETUP("accessibility_setup"),
    TYPING_SETTINGS("typing_settings"),
    AGENTIC_MODE("agentic_mode"),
    CODING("coding")
}

data class DrawerSettingSearchItem(
    val title: String,
    val subtitle: String,
    val route: LyraRoute
)

private val searchableSettings = listOf(
    DrawerSettingSearchItem("Personal & Music App", "Naam aur preferred music app package", LyraRoute.SETTINGS),
    DrawerSettingSearchItem("LYRA Persona & Language", "Hindi, English, Hinglish", LyraRoute.SETTINGS),
    DrawerSettingSearchItem("Calling / Live Voice", "Real-time duplex voice, live camera aur rainbow glow", LyraRoute.CALLING),
    DrawerSettingSearchItem("Scan (Camera)", "Object identify, text read aur translation", LyraRoute.SCAN),
    DrawerSettingSearchItem("Journal", "Dated encrypted voice/text entries", LyraRoute.JOURNAL),
    DrawerSettingSearchItem("Browser", "In-app WebView aur page reading", LyraRoute.BROWSER),
    DrawerSettingSearchItem("Notifications", "Reminders, task results aur Touch Guard alerts", LyraRoute.NOTIFICATIONS),
    DrawerSettingSearchItem("Touch Guard", "Phone security, camera alert aur siren", LyraRoute.TOUCH_GUARD),
    DrawerSettingSearchItem("Wake word & Ears", "Sensitivity aur pause-after-speak", LyraRoute.VOICE_ENGINE),
    DrawerSettingSearchItem("Skills & Tool categories", "System, Communication, Memory, Termux", LyraRoute.SETTINGS),
    DrawerSettingSearchItem("Voice engine & Brain", "Gemini, OpenRouter, DeepSeek, Groq, OpenAI", LyraRoute.VOICE_ENGINE),
    DrawerSettingSearchItem("Action log", "Approved aur cancelled tool actions", LyraRoute.ACTION_LOG),
    DrawerSettingSearchItem("Terminal (Termux)", "RUN_COMMAND setup aur self-test", LyraRoute.TERMINAL),
    DrawerSettingSearchItem("Accessibility Setup", "Screen reading, touch control & Android 13+ help", LyraRoute.ACCESSIBILITY_SETUP),
    DrawerSettingSearchItem("Typing (Realistic)", "Editors speed, coding toggle aur allowlist", LyraRoute.TYPING_SETTINGS),
    DrawerSettingSearchItem("Agentic Mode", "Multi-app automation & floating STOP overlay", LyraRoute.AGENTIC_MODE),
    DrawerSettingSearchItem("Website / Coding", "Termux coding assistant & ~/lyra-workspace/", LyraRoute.CODING),
    DrawerSettingSearchItem("Trust workspace commands", "Allowlisted workspace commands auto-approve", LyraRoute.SETTINGS),
    DrawerSettingSearchItem("Backup & Restore", "Chats, Yaadein, routines aur Journal export/import", LyraRoute.SETTINGS),
    DrawerSettingSearchItem("Theme (Dark / Light)", "Advanced settings me switch", LyraRoute.SETTINGS),
    DrawerSettingSearchItem("Reopen Setup Wizard", "Onboarding pages 1-6 dobara chalao", LyraRoute.SETTINGS)
)

@Composable
fun LyraBottomBar(
    currentRoute: String?,
    isLiveVoiceActive: Boolean = false,
    onNavigate: (LyraRoute) -> Unit,
    onCenterOrbClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LyraThemeTokens.palette
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, palette.bottomNavBg.copy(alpha = 0.96f), palette.bottomNavBg)
                )
            )
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            BottomTabItem(
                label = "Home",
                selected = currentRoute == LyraRoute.HOME.route,
                selectedIcon = Icons.Rounded.Home,
                unselectedIcon = Icons.Outlined.Home,
                accentColor = palette.accentEnd,
                testTag = "nav_home",
                onClick = { onNavigate(LyraRoute.HOME) }
            )
            BottomTabItem(
                label = "Scan",
                selected = currentRoute == LyraRoute.SCAN.route,
                selectedIcon = Icons.Rounded.DocumentScanner,
                unselectedIcon = Icons.Outlined.DocumentScanner,
                accentColor = palette.accentMint,
                testTag = "nav_scan",
                onClick = { onNavigate(LyraRoute.SCAN) }
            )
            Spacer(modifier = Modifier.width(64.dp))
            BottomTabItem(
                label = "Yaadein",
                selected = currentRoute == LyraRoute.YAADEIN.route,
                selectedIcon = Icons.Rounded.Psychology,
                unselectedIcon = Icons.Outlined.Psychology,
                accentColor = palette.accentPurple,
                testTag = "nav_yaadein",
                onClick = { onNavigate(LyraRoute.YAADEIN) }
            )
            BottomTabItem(
                label = "Chat",
                selected = currentRoute == LyraRoute.CHAT.route,
                selectedIcon = Icons.Rounded.ChatBubble,
                unselectedIcon = Icons.Outlined.ChatBubbleOutline,
                accentColor = palette.accentPink,
                testTag = "nav_chat",
                onClick = { onNavigate(LyraRoute.CHAT) }
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-14).dp)
                .size(62.dp)
                .testTag("nav_center_orb")
                .shadow(
                    elevation = 18.dp,
                    shape = CircleShape,
                    ambientColor = if (isLiveVoiceActive) palette.error else palette.accentPurple,
                    spotColor = if (isLiveVoiceActive) palette.error else palette.accentEnd
                )
                .clip(CircleShape)
                .background(
                    if (isLiveVoiceActive) Brush.radialGradient(listOf(palette.accentPink, palette.error, palette.cardShadow))
                    else Brush.radialGradient(listOf(palette.cyanGlow, palette.accentStart, palette.accentPurple))
                )
                .border(2.2.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = Color.White.copy(alpha = 0.38f)),
                    role = Role.Button,
                    onClick = onCenterOrbClick
                )
                .semantics { contentDescription = if (isLiveVoiceActive) "Stop live voice" else "Open LYRA Live Voice" },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isLiveVoiceActive) Icons.Rounded.Stop else Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun BottomTabItem(
    label: String,
    selected: Boolean,
    selectedIcon: ImageVector,
    unselectedIcon: ImageVector,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    Column(
        modifier = Modifier
            .testTag(testTag)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) accentColor.copy(alpha = if (palette.isDark) 0.18f else 0.14f)
                else Color.Transparent
            )
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) accentColor.copy(alpha = 0.55f) else Color.Transparent,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = accentColor.copy(alpha = 0.28f)),
                role = Role.Tab,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = if (selected) selectedIcon else unselectedIcon,
            contentDescription = label,
            tint = if (selected) accentColor else palette.textSecondary.copy(alpha = 0.85f),
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = if (selected) accentColor else palette.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
fun LyraDrawerContent(
    userName: String,
    currentRoute: String?,
    sessions: List<ChatSessionEntity> = emptyList(),
    activeSessionId: Long = -1L,
    onNewChat: () -> Unit = {},
    onSelectSession: (Long) -> Unit = {},
    onDeleteSession: (Long) -> Unit = {},
    onRenameSession: (Long, String) -> Unit = { _, _ -> },
    onBranchSession: (Long) -> Unit = {},
    onNavigate: (LyraRoute) -> Unit,
    onClose: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    var searchQuery by remember { mutableStateOf("") }
    var showAllSessions by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ChatSessionEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    val dateFormat = remember { SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()) }

    val filtered = remember(searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else searchableSettings.filter {
            it.title.contains(q, ignoreCase = true) || it.subtitle.contains(q, ignoreCase = true)
        }
    }
    val filteredSessions = remember(searchQuery, sessions) {
        val q = searchQuery.trim()
        if (q.isEmpty()) sessions
        else sessions.filter { it.title.contains(q, ignoreCase = true) }
    }
    val sessionTitlesById = remember(sessions) {
        sessions.associate { it.id to it.title }
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(304.dp)
            .background(Brush.verticalGradient(listOf(palette.bgTop, palette.bgBottom)))
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Brush.radialGradient(listOf(palette.cyanGlow, palette.accentStart, palette.accentPurple))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text("LYRA AI", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                Text(
                    text = if (userName.isNotBlank()) "Namaste, $userName" else "Personal AI Assistant",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(palette.cardSurface)
                .border(1.dp, palette.outline.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Search, contentDescription = "Search settings and sessions", tint = palette.textSecondary, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (searchQuery.isEmpty()) {
                    Text(
                        "Sessions ya settings dhundo",
                        color = palette.textSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary),
                    cursorBrush = SolidColor(palette.accentEnd),
                    modifier = Modifier.fillMaxWidth().testTag("drawer_search_input")
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (searchQuery.isNotBlank()) {
                SectionHeader("CHAT SESSIONS (${filteredSessions.size})")
                if (filteredSessions.isEmpty()) {
                    Text("Koi matching chat nahi mili.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                } else {
                    filteredSessions.take(12).forEach { session ->
                        DrawerSessionRow(
                            session = session,
                            parentTitle = session.parentSessionId?.let { sessionTitlesById[it] },
                            isActive = session.id == activeSessionId,
                            formattedTime = dateFormat.format(Date(session.updatedAt)),
                            onSelect = {
                                onSelectSession(session.id)
                                onNavigate(LyraRoute.CHAT)
                                onClose()
                            },
                            onBranch = {
                                onBranchSession(session.id)
                                onNavigate(LyraRoute.CHAT)
                                onClose()
                            },
                            onRename = {
                                renameTarget = session
                                renameText = session.title
                            },
                            onDelete = { onDeleteSession(session.id) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                SectionHeader("SETTINGS")
                if (filtered.isEmpty()) {
                    Text("Koi matching setting nahi mili.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary, modifier = Modifier.padding(8.dp))
                } else {
                    filtered.forEach { item ->
                        NeumorphicCard(
                            cornerRadius = 16.dp,
                            contentPadding = 12.dp,
                            onClick = {
                                onNavigate(item.route)
                                onClose()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                Text(item.title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text(item.subtitle, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            }
                        }
                    }
                }
            } else {
                // Quick New Chat button + live Sessions & History list directly inside the 3-line menu
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.horizontalGradient(listOf(palette.accentStart, palette.accentPurple, palette.accentEnd))
                        )
                        .clickable {
                            onNewChat()
                            onNavigate(LyraRoute.CHAT)
                            onClose()
                        }
                        .padding(horizontal = 14.dp)
                        .testTag("drawer_new_chat_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Nayi Chat Session",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.History, contentDescription = null, tint = palette.accentEnd, modifier = Modifier.size(15.dp))
                        Text(
                            text = "SESSIONS & HISTORY",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                            color = palette.cyanGlow
                        )
                    }
                    Text(
                        text = "${sessions.size}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textSecondary
                    )
                }

                if (sessions.isEmpty()) {
                    Text(
                        text = "Abhi koi chat session nahi hai.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                } else {
                    val visibleSessions = if (showAllSessions) sessions else sessions.take(6)
                    visibleSessions.forEach { session ->
                        DrawerSessionRow(
                            session = session,
                            parentTitle = session.parentSessionId?.let { sessionTitlesById[it] },
                            isActive = session.id == activeSessionId,
                            formattedTime = dateFormat.format(Date(session.updatedAt)),
                            onSelect = {
                                onSelectSession(session.id)
                                onNavigate(LyraRoute.CHAT)
                                onClose()
                            },
                            onBranch = {
                                onBranchSession(session.id)
                                onNavigate(LyraRoute.CHAT)
                                onClose()
                            },
                            onRename = {
                                renameTarget = session
                                renameText = session.title
                            },
                            onDelete = { onDeleteSession(session.id) }
                        )
                    }
                    if (sessions.size > 6) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showAllSessions = !showAllSessions }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = if (showAllSessions) "Kam sessions dikhao" else "Saari history dekho (${sessions.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.accentEnd
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                HorizontalDivider(color = palette.outline.copy(alpha = 0.25f))

                DrawerNavRow("Home", Icons.Outlined.Home, currentRoute == LyraRoute.HOME.route, palette.accentEnd) {
                    onNavigate(LyraRoute.HOME); onClose()
                }
                SectionHeader("KAAM-KAAJ")
                if (FeatureFlags.ENABLE_CODING_ASSISTANT) {
                    DrawerNavRow("Website / Coding", Icons.Outlined.Code, currentRoute == LyraRoute.CODING.route, palette.accentMint) {
                        onNavigate(LyraRoute.CODING); onClose()
                    }
                }
                if (FeatureFlags.ENABLE_BROWSER) {
                    DrawerNavRow("Browser", Icons.Outlined.Language, currentRoute == LyraRoute.BROWSER.route, palette.accentStart) {
                        onNavigate(LyraRoute.BROWSER); onClose()
                    }
                }
                if (FeatureFlags.ENABLE_JOURNAL) {
                    DrawerNavRow("Journal", Icons.Outlined.Book, currentRoute == LyraRoute.JOURNAL.route, palette.yellowBadge) {
                        onNavigate(LyraRoute.JOURNAL); onClose()
                    }
                }
                if (FeatureFlags.ENABLE_TERMUX) {
                    DrawerNavRow("Terminal", Icons.Outlined.Terminal, currentRoute == LyraRoute.TERMINAL.route, palette.accentMint) {
                        onNavigate(LyraRoute.TERMINAL); onClose()
                    }
                }
                SectionHeader("ASSISTANT")
                if (FeatureFlags.ENABLE_LIVE_VOICE) {
                    DrawerNavRow("Live Voice", Icons.Outlined.RecordVoiceOver, currentRoute == LyraRoute.CALLING.route, palette.accentPink) {
                        onNavigate(LyraRoute.CALLING); onClose()
                    }
                }
                if (FeatureFlags.ENABLE_NOTIFICATIONS_SCREEN) {
                    DrawerNavRow("Notifications", Icons.Outlined.Notifications, currentRoute == LyraRoute.NOTIFICATIONS.route, palette.accentOrange) {
                        onNavigate(LyraRoute.NOTIFICATIONS); onClose()
                    }
                }
                DrawerNavRow("Chat", Icons.Outlined.ChatBubbleOutline, currentRoute == LyraRoute.CHAT.route, palette.accentPink) {
                    onNavigate(LyraRoute.CHAT); onClose()
                }
                DrawerNavRow("Yaadein", Icons.Outlined.Psychology, currentRoute == LyraRoute.YAADEIN.route, palette.accentPurple) {
                    onNavigate(LyraRoute.YAADEIN); onClose()
                }
                if (FeatureFlags.ENABLE_TOUCH_GUARD) {
                    DrawerNavRow("Touch Guard", Icons.Outlined.Shield, currentRoute == LyraRoute.TOUCH_GUARD.route, palette.error) {
                        onNavigate(LyraRoute.TOUCH_GUARD); onClose()
                    }
                }
                if (FeatureFlags.ENABLE_AGENTIC_MODE) {
                    DrawerNavRow("Agentic Mode", Icons.Outlined.AutoMode, currentRoute == LyraRoute.AGENTIC_MODE.route, palette.accentPurple) {
                        onNavigate(LyraRoute.AGENTIC_MODE); onClose()
                    }
                }
                if (FeatureFlags.ENABLE_REALISTIC_TYPING) {
                    DrawerNavRow("Typing", Icons.Outlined.Keyboard, currentRoute == LyraRoute.TYPING_SETTINGS.route, palette.accentOrange) {
                        onNavigate(LyraRoute.TYPING_SETTINGS); onClose()
                    }
                }
                if (FeatureFlags.ENABLE_ACCESSIBILITY) {
                    DrawerNavRow("Accessibility", Icons.Outlined.AccessibilityNew, currentRoute == LyraRoute.ACCESSIBILITY_SETUP.route, palette.cyanGlow) {
                        onNavigate(LyraRoute.ACCESSIBILITY_SETUP); onClose()
                    }
                }
                DrawerNavRow("Voice engine", Icons.Outlined.RecordVoiceOver, currentRoute == LyraRoute.VOICE_ENGINE.route, palette.yellowBadge) {
                    onNavigate(LyraRoute.VOICE_ENGINE); onClose()
                }
                DrawerNavRow("Settings", Icons.Outlined.Settings, currentRoute == LyraRoute.SETTINGS.route, palette.accentStart) {
                    onNavigate(LyraRoute.SETTINGS); onClose()
                }
            }
        }

        HorizontalDivider(color = palette.outline.copy(alpha = 0.4f))
        Spacer(modifier = Modifier.height(10.dp))
        Text("LYRA AI v${FeatureFlags.APP_VERSION_NAME}", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.cyanGlow)
    }

    val target = renameTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = palette.cardSurface,
            title = { Text("Session Rename", color = palette.textPrimary) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Naya naam") },
                    modifier = Modifier.fillMaxWidth().testTag("drawer_rename_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (renameText.isNotBlank()) {
                            onRenameSession(target.id, renameText)
                        }
                        renameTarget = null
                    }
                ) {
                    Text("Save", color = palette.accentEnd, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun DrawerSessionRow(
    session: ChatSessionEntity,
    parentTitle: String?,
    isActive: Boolean,
    formattedTime: String,
    onSelect: () -> Unit,
    onBranch: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    val isBranch = session.parentSessionId != null
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isActive) palette.accentStart.copy(alpha = if (palette.isDark) 0.24f else 0.14f)
                else palette.cardSurface.copy(alpha = 0.72f)
            )
            .border(
                width = if (isActive) 1.2.dp else 0.8.dp,
                color = if (isActive) palette.accentEnd.copy(alpha = 0.65f) else palette.outline.copy(alpha = 0.28f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onSelect)
            .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp)
            .testTag("drawer_session_row_${session.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (isBranch) Icons.Rounded.AccountTree else Icons.Outlined.ChatBubbleOutline,
            contentDescription = if (isBranch) "Branched session" else "Chat session",
            tint = if (isActive) palette.accentEnd else if (isBranch) palette.cyanGlow else palette.textSecondary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (isActive) palette.textPrimary else palette.textPrimary.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isBranch) {
                    Text(
                        text = "BRANCH",
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = palette.cyanGlow,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(palette.cyanGlow.copy(alpha = 0.16f))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
            Text(
                text = if (parentTitle != null) "$formattedTime · from ${parentTitle.take(16)}" else formattedTime,
                fontSize = 10.5.sp,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.testTag("drawer_session_menu_${session.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Session options",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Branch banao") },
                    leadingIcon = { Icon(Icons.Rounded.AccountTree, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onBranch()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Rename") },
                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Delete", color = palette.error) },
                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = palette.error) },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun DrawerNavRow(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) Brush.horizontalGradient(listOf(palette.accentStart, palette.accentPurple))
                else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = accentColor.copy(alpha = 0.25f)),
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = title, tint = if (selected) Color.White else accentColor, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = if (selected) Color.White else palette.textPrimary
        )
    }
}
