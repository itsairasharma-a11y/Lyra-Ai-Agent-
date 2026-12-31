package com.lyra.ai.ui.screens.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.config.FeatureFlags
import com.lyra.ai.core.tools.SubTaskStatus
import com.lyra.ai.core.tools.TaskItemUiState
import com.lyra.ai.core.voice.LiveVoiceState
import com.lyra.ai.core.voice.LyraLiveService
import com.lyra.ai.ui.components.LyraLoadChip
import com.lyra.ai.ui.components.LyraOrb
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.PulsingStatusDot
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.components.ShimmerLoadingBar
import com.lyra.ai.ui.components.YellowBadge
import com.lyra.ai.ui.theme.LyraThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenMenu: () -> Unit,
    onOpenChatWithPrompt: (String) -> Unit,
    onOpenChatWithAttachment: (Uri) -> Unit,
    onOpenVoiceEngine: () -> Unit,
    onOpenCalling: () -> Unit,
    onOpenJournal: () -> Unit,
    onOpenNotifications: () -> Unit,
    onPlayMusic: (String) -> Unit,
    onOpenThemePicker: () -> Unit = {},
    updateBanner: (@Composable () -> Unit)? = null
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val liveSnapshot by LyraLiveService.snapshot.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    var showStatusSheet by remember { mutableStateOf(false) }
    var showMoodDialog by remember { mutableStateOf(false) }
    var showMusicDialog by remember { mutableStateOf(false) }

    var now by remember { mutableStateOf(Date()) }
    LifecycleResumeEffect(Unit) {
        now = Date()
        onPauseOrDispose {}
    }
    val dateNumber = remember(now) { SimpleDateFormat("d MMM", Locale.getDefault()).format(now) }
    val weekdayName = remember(now) { SimpleDateFormat("EEEE", Locale.getDefault()).format(now) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onOpenChatWithAttachment(uri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "LYRA",
            leftIcon = Icons.Outlined.Menu,
            leftContentDescription = "Open side menu",
            onLeftClick = onOpenMenu,
            rightContent = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoundIconButton(
                        icon = Icons.Outlined.Palette,
                        contentDescription = "Theme and customize",
                        tint = palette.accentPink,
                        onClick = onOpenThemePicker,
                        testTag = "home_theme_button"
                    )
                    RoundIconButton(
                        icon = Icons.Outlined.Notifications,
                        contentDescription = "Notifications",
                        onClick = {
                            if (FeatureFlags.ENABLE_NOTIFICATIONS_SCREEN) onOpenNotifications()
                            else showStatusSheet = true
                        },
                        testTag = "home_bell_button"
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(6.dp))

            // Greeting header with vibrant colorful gradient title
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.greeting,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.cyanGlow
                    )
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .background(palette.accentPurple.copy(alpha = if (palette.isDark) 0.22f else 0.14f))
                            .border(1.dp, palette.accentPurple.copy(alpha = 0.55f), RoundedCornerShape(50))
                            .clickable(onClick = onOpenVoiceEngine)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("home_model_badge"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = palette.yellowBadge,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = state.selectedModelId
                                .removePrefix("gemini-")
                                .replace("-preview", "")
                                .replace("-", " ")
                                .replaceFirstChar { it.uppercase() },
                            color = palette.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = state.userName.ifBlank { "Dost" },
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        brush = Brush.horizontalGradient(
                            listOf(palette.textPrimary, palette.accentEnd, palette.accentPurple)
                        )
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                val statusLine = when {
                    !state.hasActiveKey -> "API key baaki hai — tap karke jodo"
                    liveSnapshot.isServiceRunning && liveSnapshot.muted -> "Mic mute hai — unmute ya live tap karo"
                    liveSnapshot.state == LiveVoiceState.LISTENING -> "Listening... (live tap karo)"
                    liveSnapshot.state == LiveVoiceState.SPEAKING -> "LYRA bol rahi hai..."
                    liveSnapshot.state == LiveVoiceState.THINKING -> "Soch rahi hoon..."
                    liveSnapshot.state == LiveVoiceState.SLEEPING -> "Sleeping — Wake tap karo"
                    liveSnapshot.state == LiveVoiceState.CONNECTING -> "Live voice connect ho raha hai..."
                    else -> "Mic ready — live baat karne ke liye tap karo"
                }
                val statusDotColor = when {
                    !state.hasActiveKey -> palette.yellowBadge
                    liveSnapshot.muted -> palette.yellowBadge
                    liveSnapshot.state in setOf(LiveVoiceState.LISTENING, LiveVoiceState.SPEAKING) -> palette.success
                    liveSnapshot.state == LiveVoiceState.THINKING -> palette.yellowBadge
                    liveSnapshot.state == LiveVoiceState.ERROR -> palette.error
                    else -> palette.accentEnd
                }
                val isLiveBusy = liveSnapshot.isServiceRunning && liveSnapshot.state in setOf(
                    LiveVoiceState.CONNECTING,
                    LiveVoiceState.LISTENING,
                    LiveVoiceState.THINKING,
                    LiveVoiceState.SPEAKING
                )
                if (isLiveBusy) {
                    LyraLoadChip(
                        label = statusLine.removeSuffix("..."),
                        accentStart = statusDotColor,
                        accentEnd = palette.accentEnd,
                        showWaveDots = true,
                        compact = true,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable(onClick = {
                                if (state.hasActiveKey) onOpenCalling()
                                else onOpenVoiceEngine()
                            }),
                        testTag = "home_live_status_chip"
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = {
                                if (state.hasActiveKey) onOpenCalling()
                                else onOpenVoiceEngine()
                            })
                            .padding(vertical = 4.dp, horizontal = 2.dp)
                            .testTag("home_live_status_chip")
                    ) {
                        PulsingStatusDot(
                            color = statusDotColor,
                            active = state.hasActiveKey,
                            size = 7.dp
                        )
                        Text(
                            text = statusLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (updateBanner != null) {
                Spacer(modifier = Modifier.height(10.dp))
                updateBanner()
            }

            // Live multi-task checklist card with red STOP button
            if (state.tasks.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                LiveTaskChecklistCard(
                    goal = state.lastTaskGoal,
                    tasks = state.tasks,
                    isRunning = state.isTaskRunning,
                    onStopAll = viewModel::stopAllTasks,
                    onDismiss = viewModel::clearCompletedTasks
                )
            } else {
                Spacer(modifier = Modifier.height(12.dp))
                LyraOrb(
                    size = 195.dp,
                    contentDescription = "Tap LYRA orb to open chat",
                    onClick = { onOpenChatWithPrompt("") },
                    modifier = Modifier.testTag("home_lyra_orb")
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Daily life pill chips: Gaane & Journal
            if (FeatureFlags.ENABLE_MUSIC || FeatureFlags.ENABLE_JOURNAL) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (FeatureFlags.ENABLE_MUSIC) {
                        NeumorphicCard(
                            cornerRadius = 50.dp,
                            contentPadding = 12.dp,
                            onClick = { showMusicDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_chip_gaane")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = palette.accentPink, modifier = Modifier.size(19.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Gaane", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = palette.accentPink)
                            }
                        }
                    }
                    if (FeatureFlags.ENABLE_JOURNAL) {
                        NeumorphicCard(
                            cornerRadius = 50.dp,
                            contentPadding = 12.dp,
                            onClick = onOpenJournal,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_chip_journal")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Outlined.Book, contentDescription = null, tint = palette.yellowBadge, modifier = Modifier.size(19.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Journal", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = palette.yellowBadge)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (!state.hasActiveKey) {
                NeumorphicCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    onClick = onOpenVoiceEngine
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.yellowBadge.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Key, contentDescription = null, tint = palette.yellowBadge, modifier = Modifier.size(20.dp))
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("API key jodo", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text("Voice engine me Gemini ya OpenAI-compat key save karo", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        }
                    }
                }
            }

            // Info cards: Aaj & Mood
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NeumorphicCard(modifier = Modifier.weight(1f), contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Outlined.CalendarToday, contentDescription = null, tint = palette.accentEnd, modifier = Modifier.size(16.dp))
                            Text("AAJ", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold), color = palette.accentEnd)
                        }
                        Text(dateNumber, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold), color = palette.textPrimary, maxLines = 1)
                        Text(weekdayName, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.textSecondary, maxLines = 1)
                    }
                }

                NeumorphicCard(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_mood_card"),
                    contentPadding = 16.dp,
                    onClick = { showMoodDialog = true }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Outlined.Mood, contentDescription = null, tint = palette.accentMint, modifier = Modifier.size(16.dp))
                            Text("MOOD", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold), color = palette.accentMint)
                        }
                        Text(state.moodLabel, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold), color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(state.moodNote, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }

        // Message bar: Attach, Input, Run Task (⚡), Send to Chat
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(palette.cardSurface)
                    .border(
                        1.dp,
                        palette.cardHighlight.copy(alpha = if (palette.isDark) 0.35f else 0.9f),
                        RoundedCornerShape(26.dp)
                    )
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        filePicker.launch(arrayOf("image/*", "application/pdf", "text/markdown", "text/plain"))
                    },
                    modifier = Modifier.testTag("home_attach_button")
                ) {
                    Icon(Icons.Outlined.AttachFile, contentDescription = "Attach file", tint = palette.textSecondary, modifier = Modifier.size(21.dp))
                }

                Box(modifier = Modifier.weight(1f)) {
                    if (state.messageInput.isEmpty()) {
                        Text(
                            text = "LYRA se kuch bhi poochho...",
                            color = palette.textSecondary,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = state.messageInput,
                        onValueChange = viewModel::updateDraft,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                val prompt = viewModel.consumeDraft()
                                onOpenChatWithPrompt(prompt)
                            }
                        ),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.textPrimary),
                        cursorBrush = SolidColor(palette.accentEnd),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_message_input")
                    )
                }

                // Multi-task engine trigger button
                IconButton(
                    enabled = state.messageInput.isNotBlank() && state.hasActiveKey,
                    onClick = viewModel::runAsTask,
                    modifier = Modifier.testTag("home_run_task_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Bolt,
                        contentDescription = "Run as multi-task",
                        tint = if (state.messageInput.isNotBlank() && state.hasActiveKey) palette.yellowBadge else palette.textSecondary.copy(alpha = 0.45f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(palette.accentStart, palette.accentPurple, palette.accentEnd)))
                        .clickable {
                            val prompt = viewModel.consumeDraft()
                            onOpenChatWithPrompt(prompt)
                        }
                        .testTag("home_send_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send to Chat", tint = Color.White, modifier = Modifier.size(19.dp))
                }
            }
        }
    }

    if (showStatusSheet) {
        AlertDialog(
            onDismissRequest = { showStatusSheet = false },
            containerColor = palette.cardSurface,
            icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = palette.accentEnd) },
            title = { Text("LYRA Status", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (state.hasActiveKey) "Brain: ${state.activeProvider.label} (${state.selectedModelId})"
                        else "Brain: Key missing",
                        color = palette.textPrimary,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text("Saved Yaadein: ${state.memoryCount}", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                    Text("API calls today: ${state.usageToday}", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "Tip: ⚡ button dabake multi-tasks chalao (jaise: 'Alarm lagao subah 6 baje aur Ravi ka number dhundo').",
                        color = palette.textSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showStatusSheet = false }) {
                    Text("Theek hai", color = palette.accentEnd, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showMoodDialog) {
        var labelInput by remember { mutableStateOf(state.moodLabel) }
        var noteInput by remember { mutableStateOf(state.moodNote) }
        val presets = listOf("Shaant" to "Focus mode on", "Khush" to "Energy badhiya hai", "Thaka" to "Aaram chahiye", "Motivated" to "Kaam khatam karte hain")

        AlertDialog(
            onDismissRequest = { showMoodDialog = false },
            containerColor = palette.cardSurface,
            title = { Text("Aaj ka Mood", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    presets.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pair.forEach { (l, n) ->
                                val selected = labelInput.equals(l, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (selected) palette.accentStart.copy(alpha = 0.25f) else palette.iconTile)
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) palette.accentEnd else Color.Transparent,
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        .clickable {
                                            labelInput = l
                                            noteInput = n
                                        }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(l, color = if (selected) palette.accentEnd else palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    OutlinedTextField(value = labelInput, onValueChange = { labelInput = it }, label = { Text("Mood") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = noteInput, onValueChange = { noteInput = it }, label = { Text("Short line") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            dismissButton = {
                TextButton(onClick = { showMoodDialog = false }) { Text("Cancel", color = palette.textSecondary) }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateMood(labelInput.ifBlank { "Shaant" }, noteInput.ifBlank { "Baat karne ke liye taiyaar" })
                    showMoodDialog = false
                }) {
                    Text("Save", color = palette.accentEnd, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showMusicDialog) {
        var songQuery by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showMusicDialog = false },
            containerColor = palette.cardSurface,
            icon = { Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = palette.accentEnd) },
            title = { Text("Gaane chalao", color = palette.textPrimary) },
            text = {
                OutlinedTextField(
                    value = songQuery,
                    onValueChange = { songQuery = it },
                    label = { Text("Song ya artist ka naam") },
                    placeholder = { Text("e.g. Arijit Singh lofi") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("home_music_query_input")
                )
            },
            dismissButton = {
                TextButton(onClick = { showMusicDialog = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = songQuery.isNotBlank(),
                    onClick = {
                        onPlayMusic(songQuery.trim())
                        showMusicDialog = false
                    }
                ) {
                    Text("Play", color = palette.accentEnd, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun LiveTaskChecklistCard(
    goal: String,
    tasks: List<TaskItemUiState>,
    isRunning: Boolean,
    onStopAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    NeumorphicCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_live_tasks_card"),
        contentPadding = 14.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Live Multi-Tasks", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    if (goal.isNotBlank()) {
                        Text(goal, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (isRunning) {
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(50))
                            .background(palette.error)
                            .clickable(onClick = onStopAll)
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("home_stop_tasks_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop all tasks", tint = Color.White, modifier = Modifier.size(16.dp))
                        Text("STOP", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                } else {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close checklist", tint = palette.textSecondary, modifier = Modifier.size(19.dp))
                    }
                }
            }

            if (isRunning) {
                ShimmerLoadingBar(height = 3.dp)
            }

            tasks.forEach { task ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.insetCircle)
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when (task.status) {
                        SubTaskStatus.RUNNING -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = palette.accentEnd)
                        SubTaskStatus.DONE -> Icon(Icons.Rounded.CheckCircle, contentDescription = "Done", tint = palette.success, modifier = Modifier.size(20.dp))
                        SubTaskStatus.FAILED, SubTaskStatus.CANCELLED -> Icon(Icons.Rounded.ErrorOutline, contentDescription = "Failed", tint = palette.error, modifier = Modifier.size(20.dp))
                        SubTaskStatus.QUEUED -> Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(palette.outline))
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(task.title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            YellowBadge(text = task.mode.badge)
                        }
                        if (task.activeTool != null) {
                            Text("Tool: ${task.activeTool}", color = palette.accentEnd, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(task.summary, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
