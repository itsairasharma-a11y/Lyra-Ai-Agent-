package com.lyra.ai.ui.screens.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Stop
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.lyra.ai.core.voice.LiveVoiceState
import com.lyra.ai.core.voice.LyraLiveService
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.lyra.ai.core.data.db.ChatMessageEntity
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.theme.LyraThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onOpenMenu: () -> Unit,
    onOpenVoiceEngine: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val brainState by viewModel.brainState.collectAsStateWithLifecycle()
    val codingState by viewModel.codingState.collectAsStateWithLifecycle()
    val devJobs by viewModel.devJobs.collectAsStateWithLifecycle()
    val liveSnap by LyraLiveService.snapshot.collectAsStateWithLifecycle()
    val palette = LyraThemeTokens.palette
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var showHistory by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            LyraLiveService.sendAction(context, LyraLiveService.ACTION_START)
        }
    }

    val liveActive = liveSnap.isServiceRunning && liveSnap.state in setOf(
        LiveVoiceState.CONNECTING,
        LiveVoiceState.LISTENING,
        LiveVoiceState.THINKING,
        LiveVoiceState.SPEAKING
    )

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.attachUri(context, uri)
        }
    }

    val isNearBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= total - 3
            }
        }
    }

    LaunchedEffect(state.messages.size) {
        val count = state.messages.size + if (state.isStreaming) 1 else 0
        if (count > 0) {
            listState.animateScrollToItem(count - 1)
        }
    }

    LaunchedEffect(state.streamingBuffer) {
        val count = state.messages.size + if (state.isStreaming) 1 else 0
        if (count > 0 && state.isStreaming && isNearBottom) {
            listState.scrollToItem(count - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        LyraTopBar(
            title = "Chat",
            leftIcon = Icons.Outlined.Menu,
            leftContentDescription = "Open side menu",
            onLeftClick = onOpenMenu,
            rightContent = {
                RoundIconButton(
                    icon = Icons.Outlined.History,
                    contentDescription = "Chat history",
                    onClick = { showHistory = true },
                    testTag = "chat_history_button"
                )
                RoundIconButton(
                    icon = Icons.Outlined.DeleteOutline,
                    contentDescription = "Clear chat",
                    onClick = viewModel::clearCurrentChat,
                    testTag = "chat_clear_button"
                )
            }
        )

        // Status pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (state.hasKey) palette.success else palette.yellowBadge)
            )
            Text(
                text = state.statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (state.agentToolsEnabled) palette.accentStart.copy(alpha = 0.22f)
                        else palette.cardSurface
                    )
                    .border(
                        1.dp,
                        if (state.agentToolsEnabled) palette.accentEnd.copy(alpha = 0.65f)
                        else palette.outline.copy(alpha = 0.4f),
                        RoundedCornerShape(50)
                    )
                    .clickable(onClick = viewModel::toggleAgentTools)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("chat_agent_tools_chip"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (state.agentToolsEnabled) "Agent ON" else "Chat Only",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (state.agentToolsEnabled) palette.accentEnd else palette.textSecondary
                )
            }
            if (!state.hasKey) {
                Text(
                    text = "Add key",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.accentEnd,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenVoiceEngine)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }

        // Unified Dev Mode selector (Build | Plan | Auto) + live Termux/Shizuku indicator
        DevModeStrip(
            selectedMode = codingState.devMode,
            termuxReady = state.termuxReady,
            shizukuReady = state.shizukuReady,
            onSelectMode = viewModel::setDevMode,
            onToggleDevPanel = viewModel::toggleDevPanel
        )

        // Expandable Live Development Panel integrated directly inside Chat
        LiveDevPanel(
            codingState = codingState,
            latestJob = devJobs.firstOrNull(),
            expanded = state.devPanelExpanded,
            lastBridgeCheck = state.lastBridgeCheck,
            onToggleExpand = viewModel::toggleDevPanel,
            onPause = viewModel::pauseDevJob,
            onResume = viewModel::resumeDevJob,
            onCancel = viewModel::cancelDevJob,
            onRunTermuxCheck = viewModel::runTermuxQuickCheck,
            onRunShizukuCheck = viewModel::runShizukuCheck,
            onDiscoverTools = viewModel::runTermuxToolDiscovery
        )

        // Error banner
        if (state.errorBanner != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.error.copy(alpha = 0.16f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.errorBanner.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (state.canRetry) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = viewModel::retryLastPrompt)
                            .padding(horizontal = 12.dp)
                            .testTag("chat_retry_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Retry",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.cyanGlow
                        )
                    }
                }
                IconButton(onClick = viewModel::dismissError) {
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss error", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Message list or empty state
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (state.messages.isEmpty() && !state.isStreaming) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(palette.cardSurface)
                            .border(1.dp, palette.cardHighlight.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChatBubbleOutline,
                            contentDescription = null,
                            tint = palette.accentEnd,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "LYRA se kuch bhi poochho — text likho, ya image / PDF / .md file bhejo.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        ChatBubble(message = message)
                    }
                    if (brainState.liveUserPartial.isNotBlank()) {
                        item(key = "live_user_partial") {
                            ChatBubble(
                                message = ChatMessageEntity(
                                    id = -101L,
                                    sessionId = state.activeSessionId,
                                    role = "user",
                                    content = "[Live] ${brainState.liveUserPartial}"
                                )
                            )
                        }
                    }
                    if (brainState.liveModelPartial.isNotBlank()) {
                        item(key = "live_model_partial") {
                            StreamingBubble(text = brainState.liveModelPartial)
                        }
                    }
                    if (state.isStreaming) {
                        item(key = "streaming_bubble") {
                            StreamingBubble(
                                text = state.streamingBuffer,
                                statusNote = state.streamStatusNote
                            )
                        }
                    }
                }
                if (!isNearBottom && state.messages.size > 3) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 10.dp)
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(palette.cardSurface.copy(alpha = 0.94f))
                            .border(1.2.dp, palette.accentEnd.copy(alpha = 0.6f), CircleShape)
                            .clickable {
                                val count = state.messages.size + if (state.isStreaming) 1 else 0
                                if (count > 0) {
                                    coroutineScope.launch { listState.animateScrollToItem(count - 1) }
                                }
                            }
                            .testTag("chat_jump_bottom_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Scroll to latest message",
                            tint = palette.accentEnd,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }

        // Pending attachment preview chip
        val att = state.pendingAttachment
        if (att != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.cardSurface)
                    .border(1.dp, palette.accentStart.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (att.mimeType.startsWith("image/")) {
                    AsyncImage(
                        model = att.uri,
                        contentDescription = att.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.iconTile),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.Description, contentDescription = null, tint = palette.accentEnd)
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(att.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(att.mimeType, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary, maxLines = 1)
                }
                IconButton(onClick = viewModel::clearAttachment) {
                    Icon(Icons.Outlined.Close, contentDescription = "Remove attachment", tint = palette.textSecondary)
                }
            }
        }

        // Composer input bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(palette.cardSurface)
                .border(
                    1.dp,
                    palette.cardHighlight.copy(alpha = if (palette.isDark) 0.35f else 0.9f),
                    RoundedCornerShape(26.dp)
                )
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    filePicker.launch(arrayOf("image/*", "application/pdf", "text/markdown", "text/plain"))
                },
                modifier = Modifier.testTag("chat_attach_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.AttachFile,
                    contentDescription = "Attach image, PDF or md file",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp)
            ) {
                if (state.input.isEmpty()) {
                    Text(
                        text = "LYRA se kuch bhi poochho...",
                        color = palette.textSecondary,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
                BasicTextField(
                    value = state.input,
                    onValueChange = viewModel::updateInput,
                    maxLines = 4,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.textPrimary),
                    cursorBrush = SolidColor(palette.accentEnd),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_input")
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Seamless Text <-> Gemini Live Voice switch in the SAME conversation
            IconButton(
                onClick = {
                    if (liveActive) {
                        LyraLiveService.sendAction(context, LyraLiveService.ACTION_STOP)
                    } else {
                        val hasMic = ContextCompat.checkSelfPermission(
                            context, Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasMic) {
                            LyraLiveService.sendAction(context, LyraLiveService.ACTION_START)
                        } else {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                },
                modifier = Modifier.testTag("chat_live_voice_toggle")
            ) {
                Icon(
                    imageVector = if (liveActive) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                    contentDescription = if (liveActive) "Stop Gemini Live voice" else "Start Gemini Live voice in this chat",
                    tint = if (liveActive) palette.error else palette.accentEnd,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(2.dp))

            val canSend = state.isStreaming || state.input.isNotBlank() || state.pendingAttachment != null
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            state.isStreaming -> Brush.horizontalGradient(listOf(palette.error, palette.error))
                            canSend -> Brush.horizontalGradient(listOf(palette.accentStart, palette.accentPurple, palette.accentEnd))
                            else -> Brush.horizontalGradient(listOf(palette.iconTile, palette.iconTile))
                        }
                    )
                    .clickable(enabled = canSend) {
                        if (state.isStreaming) viewModel.stopStreaming()
                        else viewModel.sendPrompt()
                    }
                    .testTag("chat_send_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.isStreaming) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                    contentDescription = if (state.isStreaming) "Stop generating" else "Send message",
                    tint = if (canSend) Color.White else palette.textSecondary.copy(alpha = 0.5f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }

    if (showHistory) {
        val dateFormat = remember { SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()) }
        AlertDialog(
            onDismissRequest = { showHistory = false },
            containerColor = palette.cardSurface,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Chat History", color = palette.textPrimary)
                    IconButton(onClick = {
                        viewModel.startNewSession()
                        showHistory = false
                    }) {
                        Icon(Icons.Rounded.Add, contentDescription = "New chat", tint = palette.accentEnd)
                    }
                }
            },
            text = {
                if (state.sessions.isEmpty()) {
                    Text("Abhi koi purani chat nahi hai.", color = palette.textSecondary)
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.sessions.take(25), key = { it.id }) { session ->
                            val isSelected = session.id == state.activeSessionId
                            NeumorphicCard(
                                cornerRadius = 14.dp,
                                contentPadding = 10.dp,
                                onClick = {
                                    viewModel.selectSession(session.id)
                                    showHistory = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = session.title,
                                            color = if (isSelected) palette.accentEnd else palette.textPrimary,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = dateFormat.format(Date(session.updatedAt)),
                                            color = palette.textSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    IconButton(onClick = { viewModel.deleteSession(session.id) }) {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = "Delete chat",
                                            tint = palette.textSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistory = false }) {
                    Text("Band karo", color = palette.accentEnd, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun ChatBubble(message: ChatMessageEntity) {
    val palette = LyraThemeTokens.palette
    val isUser = message.role == "user"

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = if (isUser) 20.dp else 6.dp,
                        bottomEnd = if (isUser) 6.dp else 20.dp
                    )
                )
                .background(
                    when {
                        message.isError -> Brush.horizontalGradient(
                            listOf(palette.error.copy(alpha = 0.22f), palette.error.copy(alpha = 0.22f))
                        )
                        isUser -> Brush.horizontalGradient(listOf(palette.accentStart, palette.accentEnd))
                        else -> Brush.horizontalGradient(listOf(palette.bubbleAssistant, palette.bubbleAssistant))
                    }
                )
                .border(
                    width = 1.dp,
                    color = when {
                        message.isError -> palette.error.copy(alpha = 0.5f)
                        isUser -> Color.White.copy(alpha = 0.2f)
                        else -> palette.cardHighlight.copy(alpha = if (palette.isDark) 0.28f else 0.7f)
                    },
                    shape = RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = if (isUser) 20.dp else 6.dp,
                        bottomEnd = if (isUser) 6.dp else 20.dp
                    )
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (message.attachmentName != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = if (message.content.isNotBlank()) 6.dp else 0.dp)
                ) {
                    if (message.attachmentUri != null && message.attachmentMime?.startsWith("image/") == true) {
                        AsyncImage(
                            model = message.attachmentUri,
                            contentDescription = message.attachmentName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            tint = if (isUser) Color.White else palette.accentEnd,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = message.attachmentName,
                        color = if (isUser) Color.White.copy(alpha = 0.9f) else palette.textSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (message.content.isNotBlank()) {
                Text(
                    text = message.content,
                    color = if (isUser) Color.White else palette.textPrimary,
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }
    }
}

@Composable
private fun StreamingBubble(
    text: String,
    statusNote: String? = null
) {
    val palette = LyraThemeTokens.palette
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 6.dp))
                .background(palette.bubbleAssistant)
                .border(
                    1.dp,
                    palette.accentStart.copy(alpha = 0.4f),
                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 6.dp)
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = text.ifEmpty { statusNote ?: "Soch rahi hoon..." },
                color = if (text.isEmpty() && statusNote != null) palette.cyanGlow else palette.textPrimary,
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}
