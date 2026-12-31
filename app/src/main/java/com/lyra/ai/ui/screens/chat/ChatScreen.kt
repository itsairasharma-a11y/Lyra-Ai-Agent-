package com.lyra.ai.ui.screens.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.lyra.ai.core.data.MediaStorageHelper
import com.lyra.ai.core.data.db.ChatMessageEntity
import com.lyra.ai.core.data.db.ChatSessionEntity
import com.lyra.ai.core.llm.MediaIntent
import com.lyra.ai.core.voice.LiveVoiceState
import com.lyra.ai.core.voice.LyraLiveService
import com.lyra.ai.ui.components.ColorfulRichText
import com.lyra.ai.ui.components.LyraLoadChip
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.PulsingStatusDot
import com.lyra.ai.ui.components.QuickPromptChipSpec
import com.lyra.ai.ui.components.QuickPromptChipsRow
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.components.ShimmerLoadingBar
import com.lyra.ai.ui.components.TypingWaveDots
import com.lyra.ai.ui.theme.LyraThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    var renameTarget by remember { mutableStateOf<ChatSessionEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var previewImageUri by remember { mutableStateOf<String?>(null) }
    var previewVideoUri by remember { mutableStateOf<String?>(null) }

    val activeSession = remember(state.sessions, state.activeSessionId) {
        state.sessions.firstOrNull { it.id == state.activeSessionId }
    }
    val parentSession = remember(state.sessions, activeSession) {
        val pid = activeSession?.parentSessionId
        if (pid != null) state.sessions.firstOrNull { it.id == pid } else null
    }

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

    val photoVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachUri(context, uri)
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.attachUri(context, uri)
        }
    }

    LaunchedEffect(state.actionToast) {
        if (state.actionToast != null) {
            delay(2_500L)
            viewModel.clearActionToast()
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

        // Status pill with pulsing dot and animated Agent chip
        val agentBg by animateColorAsState(
            targetValue = if (state.agentToolsEnabled) palette.accentStart.copy(alpha = if (palette.isDark) 0.28f else 0.16f)
            else palette.cardSurface,
            animationSpec = tween(220),
            label = "agent_chip_bg"
        )
        val agentBorder by animateColorAsState(
            targetValue = if (state.agentToolsEnabled) palette.accentEnd.copy(alpha = 0.8f)
            else palette.outline.copy(alpha = 0.4f),
            animationSpec = tween(220),
            label = "agent_chip_border"
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PulsingStatusDot(
                color = if (state.isStreaming) palette.accentPink
                else if (state.hasKey) palette.success
                else palette.yellowBadge,
                active = state.isStreaming || state.hasKey || liveActive,
                size = 7.dp
            )
            Text(
                text = state.statusText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    brush = Brush.horizontalGradient(
                        if (state.isStreaming) listOf(palette.accentEnd, palette.accentPink, palette.accentPurple)
                        else listOf(palette.cyanGlow, palette.textSecondary)
                    )
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(50))
                    .background(agentBg)
                    .border(1.1.dp, agentBorder, RoundedCornerShape(50))
                    .clickable(onClick = viewModel::toggleAgentTools)
                    .padding(horizontal = 11.dp, vertical = 5.dp)
                    .testTag("chat_agent_tools_chip"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (state.agentToolsEnabled) "✦ Agent ON" else "Chat Only",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (state.agentToolsEnabled) palette.accentEnd else palette.textSecondary
                )
            }
            if (!state.hasKey) {
                Text(
                    text = "Add key",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = palette.accentPink,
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

        // Polished animated load chips row for active AI, media, live voice, or build states
        val showActiveLoadChips = state.isStreaming ||
            state.activeMediaTask != MediaIntent.NONE ||
            liveActive ||
            (codingState.running && !codingState.paused)
        AnimatedVisibility(
            visible = showActiveLoadChips,
            enter = fadeIn(tween(220)) + expandVertically(expandFrom = Alignment.Top),
            exit = fadeOut(tween(180)) + shrinkVertically(shrinkTowards = Alignment.Top)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.activeMediaTask == MediaIntent.IMAGE) {
                    LyraLoadChip(
                        label = "Photo bana rahi hoon",
                        icon = Icons.Outlined.Image,
                        accentStart = palette.accentPurple,
                        accentEnd = palette.accentPink,
                        compact = true,
                        testTag = "chat_load_chip_image"
                    )
                } else if (state.activeMediaTask == MediaIntent.VIDEO) {
                    LyraLoadChip(
                        label = "Video render ho raha hai",
                        icon = Icons.Outlined.Movie,
                        accentStart = palette.accentStart,
                        accentEnd = palette.cyanGlow,
                        compact = true,
                        testTag = "chat_load_chip_video"
                    )
                } else if (state.isStreaming) {
                    LyraLoadChip(
                        label = state.streamStatusNote?.take(28)
                            ?: if (state.streamingBuffer.isEmpty()) "Soch rahi hoon" else "Likh rahi hoon",
                        icon = Icons.Rounded.AutoAwesome,
                        accentStart = palette.accentStart,
                        accentEnd = palette.accentEnd,
                        animateIconSpin = true,
                        compact = true,
                        testTag = "chat_load_chip_streaming"
                    )
                }
                if (liveActive) {
                    LyraLoadChip(
                        label = when (liveSnap.state) {
                            LiveVoiceState.CONNECTING -> "Voice connect ho raha hai"
                            LiveVoiceState.LISTENING -> "Sun rahi hoon"
                            LiveVoiceState.THINKING -> "Voice soch rahi hai"
                            LiveVoiceState.SPEAKING -> "LYRA bol rahi hai"
                            else -> "Live Voice ON"
                        },
                        accentStart = palette.accentMint,
                        accentEnd = palette.cyanGlow,
                        compact = true,
                        testTag = "chat_load_chip_live"
                    )
                }
                if (codingState.running && !codingState.paused) {
                    LyraLoadChip(
                        label = "Build chal raha hai",
                        icon = Icons.Outlined.Code,
                        accentStart = palette.accentOrange,
                        accentEnd = palette.yellowBadge,
                        compact = true,
                        testTag = "chat_load_chip_build"
                    )
                }
            }
        }

        // Active branch lineage indicator pill (tap to jump back to parent session)
        if (activeSession?.parentSessionId != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.cyanGlow.copy(alpha = 0.14f))
                    .border(1.dp, palette.cyanGlow.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .clickable(enabled = parentSession != null) {
                        parentSession?.let { viewModel.selectSession(it.id) }
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("chat_active_branch_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountTree,
                    contentDescription = "Branched chat",
                    tint = palette.cyanGlow,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (parentSession != null) {
                        "Branch of: ${parentSession.title} · tap to open parent"
                    } else {
                        "Branched chat: ${activeSession.title}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Error banner with smooth animated reveal
        AnimatedVisibility(
            visible = state.errorBanner != null,
            enter = fadeIn(tween(200)) + slideInVertically { -it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically { -it / 2 }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(palette.error.copy(alpha = 0.22f), palette.accentPink.copy(alpha = 0.14f))
                        )
                    )
                    .border(1.dp, palette.error.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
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
                            .clickable { viewModel.retryLastPrompt(context = context) }
                            .padding(horizontal = 12.dp)
                            .testTag("chat_retry_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Retry",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = palette.cyanGlow
                        )
                    }
                }
                IconButton(onClick = viewModel::dismissError) {
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss error", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Message list or colourful empty state
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (state.messages.isEmpty() && !state.isStreaming) {
                val emptyPulse = rememberInfiniteTransition(label = "empty_orb_pulse")
                val orbScale by emptyPulse.animateFloat(
                    initialValue = 0.96f,
                    targetValue = 1.05f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1800, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "empty_orb_scale"
                )
                val quickPrompts = remember(palette) {
                    listOf(
                        QuickPromptChipSpec(
                            label = "Photo banao",
                            prompt = "Ek sunset mountain lake ki sundar photo banao",
                            icon = Icons.Outlined.Image,
                            accentStart = palette.accentPurple,
                            accentEnd = palette.accentPink,
                            testTag = "chat_quick_photo"
                        ),
                        QuickPromptChipSpec(
                            label = "Video banao",
                            prompt = "Ocean waves ka cinematic short video banao",
                            icon = Icons.Outlined.Movie,
                            accentStart = palette.accentStart,
                            accentEnd = palette.cyanGlow,
                            testTag = "chat_quick_video"
                        ),
                        QuickPromptChipSpec(
                            label = "Website code",
                            prompt = "Ek modern portfolio website ka clean HTML/CSS code likho",
                            icon = Icons.Outlined.Code,
                            accentStart = palette.accentMint,
                            accentEnd = palette.accentEnd,
                            testTag = "chat_quick_code"
                        ),
                        QuickPromptChipSpec(
                            label = "Kuch naya batao",
                            prompt = "Aaj mujhe 3 interesting tech facts colourful bullets me batao",
                            icon = Icons.Rounded.AutoAwesome,
                            accentStart = palette.accentOrange,
                            accentEnd = palette.yellowBadge,
                            testTag = "chat_quick_facts"
                        )
                    )
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(82.dp)
                            .scale(orbScale)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        palette.accentStart.copy(alpha = 0.32f),
                                        palette.accentPurple.copy(alpha = 0.18f),
                                        palette.cardSurface
                                    )
                                )
                            )
                            .border(
                                width = 1.6.dp,
                                brush = Brush.linearGradient(
                                    listOf(palette.accentEnd, palette.accentPurple, palette.accentPink)
                                ),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = palette.cyanGlow,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Namaste! Kya banayein aaj?",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            brush = Brush.horizontalGradient(
                                listOf(palette.accentEnd, palette.accentPurple, palette.accentPink)
                            )
                        ),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "LYRA se seedha chat me kuch bhi poochho — 'photo banao', 'video banao', ya code likhwao.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    QuickPromptChipsRow(
                        chips = quickPrompts,
                        onSelectPrompt = { prompt ->
                            viewModel.updateInput(prompt)
                            viewModel.sendPrompt(context = context)
                        }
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
                        ChatBubble(
                            message = message,
                            modifier = Modifier.animateItem(
                                fadeInSpec = tween(220),
                                placementSpec = spring(dampingRatio = 0.8f, stiffness = 420f),
                                fadeOutSpec = tween(160)
                            ),
                            onOpenImage = { previewImageUri = it },
                            onOpenVideo = { previewVideoUri = it },
                            onSaveMedia = { uri, name, mime ->
                                viewModel.saveMediaToGallery(context, uri, name, mime)
                            },
                            onShareMedia = { uri, mime ->
                                MediaStorageHelper.shareMedia(context, uri, mime)
                            },
                            onBranchMessage = if (message.id > 0L) {
                                { viewModel.branchFromMessage(message.id) }
                            } else null
                        )
                    }
                    if (brainState.liveUserPartial.isNotBlank()) {
                        item(key = "live_user_partial") {
                            ChatBubble(
                                message = ChatMessageEntity(
                                    id = -101L,
                                    sessionId = state.activeSessionId,
                                    role = "user",
                                    content = "[Live] ${brainState.liveUserPartial}"
                                ),
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                    if (brainState.liveModelPartial.isNotBlank()) {
                        item(key = "live_model_partial") {
                            StreamingBubble(
                                text = brainState.liveModelPartial,
                                modelLabel = liveSnap.activeModelId.takeIf { it.isNotBlank() }?.let { "Live · $it" },
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                    if (state.isStreaming) {
                        item(key = "streaming_bubble") {
                            StreamingBubble(
                                text = state.streamingBuffer,
                                statusNote = state.streamStatusNote,
                                modelLabel = state.streamingModelLabel,
                                mediaIntent = state.activeMediaTask,
                                modifier = Modifier.animateItem()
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

        // Action confirmation toast pill (e.g. saved to gallery)
        AnimatedVisibility(
            visible = state.actionToast != null,
            enter = fadeIn(tween(200)) + slideInVertically { it / 2 },
            exit = fadeOut(tween(180)) + slideOutVertically { it / 2 }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(palette.success.copy(alpha = 0.24f), palette.accentMint.copy(alpha = 0.14f))
                        )
                    )
                    .border(1.dp, palette.success.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.actionToast.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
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
                when {
                    att.mimeType.startsWith("image/") -> {
                        AsyncImage(
                            model = att.uri,
                            contentDescription = att.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                    att.mimeType.startsWith("video/") -> {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.accentPurple.copy(alpha = 0.25f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Videocam, contentDescription = null, tint = palette.accentEnd)
                        }
                    }
                    else -> {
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

        // Composer input bar with colourful animated border and send/stop morph
        val composerBorderColor by animateColorAsState(
            targetValue = when (state.activeMediaTask) {
                MediaIntent.IMAGE -> palette.accentPurple.copy(alpha = 0.85f)
                MediaIntent.VIDEO -> palette.cyanGlow.copy(alpha = 0.85f)
                MediaIntent.NONE -> if (state.isStreaming) palette.accentPink.copy(alpha = 0.72f)
                else palette.accentEnd.copy(alpha = if (palette.isDark) 0.45f else 0.55f)
            },
            animationSpec = tween(260),
            label = "composer_border_color"
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(palette.cardSurface)
                .border(
                    width = if (state.isStreaming || state.activeMediaTask != MediaIntent.NONE) 1.4.dp else 1.1.dp,
                    brush = Brush.horizontalGradient(
                        listOf(composerBorderColor, palette.accentPurple.copy(alpha = 0.6f), palette.accentStart.copy(alpha = 0.55f))
                    ),
                    shape = RoundedCornerShape(26.dp)
                )
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    photoVideoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                },
                modifier = Modifier.testTag("chat_photo_video_picker")
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhotoLibrary,
                    contentDescription = "Pick photo or video",
                    tint = palette.accentPink,
                    modifier = Modifier.size(21.dp)
                )
            }

            IconButton(
                onClick = {
                    filePicker.launch(
                        arrayOf("image/*", "video/*", "application/pdf", "text/markdown", "text/plain")
                    )
                },
                modifier = Modifier.testTag("chat_attach_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.AttachFile,
                    contentDescription = "Attach file",
                    tint = palette.accentMint,
                    modifier = Modifier.size(21.dp)
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp)
            ) {
                if (state.input.isEmpty()) {
                    Text(
                        text = "Chat, photo ya video likho...",
                        color = palette.textSecondary.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
                            state.isStreaming -> Brush.horizontalGradient(listOf(palette.error, palette.accentPink))
                            canSend -> Brush.horizontalGradient(listOf(palette.accentStart, palette.accentPurple, palette.accentPink))
                            else -> Brush.horizontalGradient(listOf(palette.iconTile, palette.iconTile))
                        }
                    )
                    .clickable(enabled = canSend) {
                        if (state.isStreaming) viewModel.stopStreaming()
                        else viewModel.sendPrompt(context = context)
                    }
                    .testTag("chat_send_button"),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = state.isStreaming,
                    transitionSpec = {
                        (scaleIn(initialScale = 0.7f, animationSpec = spring(dampingRatio = 0.65f)) + fadeIn(tween(140))) togetherWith
                            (scaleOut(targetScale = 0.7f, animationSpec = tween(120)) + fadeOut(tween(120)))
                    },
                    label = "send_stop_morph"
                ) { streaming ->
                    Icon(
                        imageVector = if (streaming) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                        contentDescription = if (streaming) "Stop generating" else "Send message",
                        tint = if (canSend) Color.White else palette.textSecondary.copy(alpha = 0.5f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    if (showHistory) {
        val dateFormat = remember { SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()) }
        val titlesById = remember(state.sessions) { state.sessions.associate { it.id to it.title } }
        AlertDialog(
            onDismissRequest = { showHistory = false },
            containerColor = palette.cardSurface,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Sessions & History", color = palette.textPrimary)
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
                        modifier = Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.sessions, key = { it.id }) { session ->
                            val isSelected = session.id == state.activeSessionId
                            val isBranch = session.parentSessionId != null
                            val pTitle = session.parentSessionId?.let { titlesById[it] }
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
                                    Icon(
                                        imageVector = if (isBranch) Icons.Rounded.AccountTree else Icons.Outlined.ChatBubbleOutline,
                                        contentDescription = null,
                                        tint = if (isSelected) palette.accentEnd else if (isBranch) palette.cyanGlow else palette.textSecondary,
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
                                                color = if (isSelected) palette.accentEnd else palette.textPrimary,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (isBranch) {
                                                Text(
                                                    text = "BRANCH",
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = palette.cyanGlow
                                                )
                                            }
                                        }
                                        Text(
                                            text = if (pTitle != null) {
                                                "${dateFormat.format(Date(session.updatedAt))} · from ${pTitle.take(14)}"
                                            } else {
                                                dateFormat.format(Date(session.updatedAt))
                                            },
                                            color = palette.textSecondary,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            viewModel.branchSession(session.id)
                                            showHistory = false
                                        }
                                    ) {
                                        Icon(
                                            Icons.Rounded.AccountTree,
                                            contentDescription = "Branch session",
                                            tint = palette.cyanGlow,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            renameTarget = session
                                            renameText = session.title
                                        }
                                    ) {
                                        Icon(
                                            Icons.Outlined.Edit,
                                            contentDescription = "Rename chat",
                                            tint = palette.textSecondary,
                                            modifier = Modifier.size(18.dp)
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
    val targetRename = renameTarget
    if (targetRename != null) {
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
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (renameText.isNotBlank()) {
                            viewModel.renameSession(targetRename.id, renameText)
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
    if (previewImageUri != null) {
        MediaImagePreviewDialog(
            uriString = previewImageUri.orEmpty(),
            onDismiss = { previewImageUri = null }
        )
    }

    if (previewVideoUri != null) {
        MediaVideoPreviewDialog(
            uriString = previewVideoUri.orEmpty(),
            onDismiss = { previewVideoUri = null }
        )
    }
}

@Composable
private fun ModelBadgePill(
    modelLabel: String,
    modifier: Modifier = Modifier,
    animateSparkle: Boolean = false
) {
    val palette = LyraThemeTokens.palette
    val spin = if (animateSparkle) {
        val transition = rememberInfiniteTransition(label = "badge_sparkle")
        val deg by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(2400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "badge_spin"
        )
        deg
    } else 0f

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        palette.accentStart.copy(alpha = if (palette.isDark) 0.28f else 0.14f),
                        palette.accentPurple.copy(alpha = if (palette.isDark) 0.24f else 0.12f)
                    )
                )
            )
            .border(
                width = 0.9.dp,
                brush = Brush.horizontalGradient(
                    listOf(palette.accentEnd.copy(alpha = 0.65f), palette.accentPink.copy(alpha = 0.5f))
                ),
                shape = RoundedCornerShape(50)
            )
            .padding(horizontal = 9.dp, vertical = 3.5.dp)
            .testTag("chat_model_badge"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.AutoAwesome,
            contentDescription = null,
            tint = palette.accentEnd,
            modifier = Modifier
                .size(11.dp)
                .then(if (animateSparkle) Modifier.rotate(spin) else Modifier)
        )
        Text(
            text = modelLabel,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelSmall.copy(
                brush = Brush.horizontalGradient(
                    listOf(palette.cyanGlow, palette.accentPink)
                )
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessageEntity,
    modifier: Modifier = Modifier,
    onOpenImage: (String) -> Unit = {},
    onOpenVideo: (String) -> Unit = {},
    onSaveMedia: (uri: String, name: String, mime: String) -> Unit = { _, _, _ -> },
    onShareMedia: (uri: String, mime: String) -> Unit = { _, _ -> },
    onBranchMessage: (() -> Unit)? = null
) {
    val palette = LyraThemeTokens.palette
    val isUser = message.role == "user"
    val mime = message.attachmentMime.orEmpty()
    val uriStr = message.attachmentUri
    val isImage = uriStr != null && mime.startsWith("image/")
    val isVideo = uriStr != null && mime.startsWith("video/")
    val bubbleShape = RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomStart = if (isUser) 20.dp else 6.dp,
        bottomEnd = if (isUser) 6.dp else 20.dp
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 316.dp)
                .clip(bubbleShape)
                .background(
                    when {
                        message.isError -> Brush.linearGradient(
                            listOf(palette.error.copy(alpha = 0.24f), palette.accentPink.copy(alpha = 0.16f))
                        )
                        isUser -> Brush.linearGradient(
                            listOf(palette.accentStart, palette.accentPurple, palette.accentPink)
                        )
                        else -> Brush.linearGradient(
                            listOf(
                                palette.bubbleAssistant,
                                palette.accentPurple.copy(alpha = if (palette.isDark) 0.16f else 0.08f)
                            )
                        )
                    }
                )
                .border(
                    width = 1.dp,
                    brush = when {
                        message.isError -> Brush.horizontalGradient(
                            listOf(palette.error.copy(alpha = 0.7f), palette.accentPink.copy(alpha = 0.5f))
                        )
                        isUser -> Brush.horizontalGradient(
                            listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.15f))
                        )
                        else -> Brush.linearGradient(
                            listOf(
                                palette.accentEnd.copy(alpha = if (palette.isDark) 0.45f else 0.5f),
                                palette.accentPurple.copy(alpha = if (palette.isDark) 0.35f else 0.38f),
                                palette.accentPink.copy(alpha = if (palette.isDark) 0.28f else 0.32f)
                            )
                        )
                    },
                    shape = bubbleShape
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (!isUser && !message.modelUsed.isNullOrBlank()) {
                ModelBadgePill(
                    modelLabel = message.modelUsed,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            if (isImage && !isUser && uriStr != null) {
                AsyncImage(
                    model = uriStr,
                    contentDescription = message.attachmentName ?: "Generated image",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 260.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenImage(uriStr) }
                        .testTag("chat_generated_image")
                )
                MediaActionRow(
                    onSave = {
                        onSaveMedia(uriStr, message.attachmentName ?: "lyra_image.png", mime.ifBlank { "image/png" })
                    },
                    onShare = { onShareMedia(uriStr, mime.ifBlank { "image/png" }) }
                )
            } else if (isVideo && uriStr != null) {
                VideoPreviewCard(
                    title = message.attachmentName ?: if (isUser) "Attached video" else "Generated video",
                    isUser = isUser,
                    onClick = { onOpenVideo(uriStr) }
                )
                if (!isUser) {
                    MediaActionRow(
                        onSave = {
                            onSaveMedia(uriStr, message.attachmentName ?: "lyra_video.mp4", mime.ifBlank { "video/mp4" })
                        },
                        onShare = { onShareMedia(uriStr, mime.ifBlank { "video/mp4" }) }
                    )
                }
            } else if (message.attachmentName != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .padding(bottom = if (message.content.isNotBlank()) 6.dp else 0.dp)
                        .let { mod ->
                            if (isImage && uriStr != null) mod.clickable { onOpenImage(uriStr) } else mod
                        }
                ) {
                    if (isImage && uriStr != null) {
                        AsyncImage(
                            model = uriStr,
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
                if ((isImage && !isUser) || isVideo) {
                    Spacer(modifier = Modifier.height(6.dp))
                }
                ColorfulRichText(
                    text = message.content,
                    isUser = isUser,
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            if (onBranchMessage != null && !isUser && !message.isError) {
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .background(palette.cardSurface.copy(alpha = 0.65f))
                            .border(0.8.dp, palette.cyanGlow.copy(alpha = 0.35f), RoundedCornerShape(50))
                            .clickable(onClick = onBranchMessage)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                            .testTag("chat_branch_message_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountTree,
                            contentDescription = "Branch from this reply",
                            tint = palette.cyanGlow,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "Branch",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.cyanGlow
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPreviewCard(
    title: String,
    isUser: Boolean,
    onClick: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    if (isUser) listOf(Color.Black.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.55f))
                    else listOf(palette.accentStart.copy(alpha = 0.25f), palette.accentPurple.copy(alpha = 0.35f), palette.cardSurface)
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("chat_video_card"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.52f))
                .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Play video",
                tint = Color.White,
                modifier = Modifier.size(32.dp)
            )
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Videocam,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = title,
                color = Color.White,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MediaActionRow(
    onSave: () -> Unit,
    onShare: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(50))
                .background(palette.cardSurface.copy(alpha = 0.85f))
                .border(1.dp, palette.outline.copy(alpha = 0.35f), RoundedCornerShape(50))
                .clickable(onClick = onSave)
                .padding(horizontal = 12.dp, vertical = 7.dp)
                .testTag("media_save_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = "Save to gallery",
                tint = palette.accentEnd,
                modifier = Modifier.size(15.dp)
            )
            Text("Save", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
        }
        Row(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(50))
                .background(palette.cardSurface.copy(alpha = 0.85f))
                .border(1.dp, palette.outline.copy(alpha = 0.35f), RoundedCornerShape(50))
                .clickable(onClick = onShare)
                .padding(horizontal = 12.dp, vertical = 7.dp)
                .testTag("media_share_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Share,
                contentDescription = "Share media",
                tint = palette.cyanGlow,
                modifier = Modifier.size(15.dp)
            )
            Text("Share", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
        }
    }
}

@Composable
private fun StreamingBubble(
    text: String,
    statusNote: String? = null,
    modelLabel: String? = null,
    mediaIntent: MediaIntent = MediaIntent.NONE,
    modifier: Modifier = Modifier
) {
    val palette = LyraThemeTokens.palette
    val borderTransition = rememberInfiniteTransition(label = "streaming_bubble_border")
    val glowAlpha by borderTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "stream_border_alpha"
    )
    val shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 6.dp)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 316.dp)
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            palette.bubbleAssistant,
                            palette.accentStart.copy(alpha = if (palette.isDark) 0.16f else 0.08f)
                        )
                    )
                )
                .border(
                    width = 1.25.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            palette.accentEnd.copy(alpha = glowAlpha),
                            palette.accentPurple.copy(alpha = glowAlpha),
                            palette.accentPink.copy(alpha = glowAlpha * 0.85f)
                        )
                    ),
                    shape = shape
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (!modelLabel.isNullOrBlank()) {
                ModelBadgePill(
                    modelLabel = modelLabel,
                    animateSparkle = true
                )
            }
            if (text.isEmpty()) {
                val loadLabel = when {
                    !statusNote.isNullOrBlank() -> statusNote
                    mediaIntent == MediaIntent.IMAGE -> "Photo bana rahi hoon"
                    mediaIntent == MediaIntent.VIDEO -> "Video render ho raha hai"
                    else -> "Soch rahi hoon"
                }
                LyraLoadChip(
                    label = loadLabel,
                    icon = when (mediaIntent) {
                        MediaIntent.IMAGE -> Icons.Outlined.Image
                        MediaIntent.VIDEO -> Icons.Outlined.Movie
                        MediaIntent.NONE -> Icons.Rounded.AutoAwesome
                    },
                    accentStart = when (mediaIntent) {
                        MediaIntent.IMAGE -> palette.accentPurple
                        MediaIntent.VIDEO -> palette.accentStart
                        MediaIntent.NONE -> palette.accentStart
                    },
                    accentEnd = when (mediaIntent) {
                        MediaIntent.IMAGE -> palette.accentPink
                        MediaIntent.VIDEO -> palette.cyanGlow
                        MediaIntent.NONE -> palette.accentEnd
                    },
                    animateIconSpin = mediaIntent == MediaIntent.NONE,
                    showWaveDots = true,
                    compact = true,
                    testTag = "chat_streaming_load_chip"
                )
                ShimmerLoadingBar(height = 3.dp)
            } else {
                ColorfulRichText(
                    text = text,
                    isUser = false,
                    style = MaterialTheme.typography.bodyLarge,
                    showStreamingCursor = true
                )
                TypingWaveDots(dotSize = 4.dp)
            }
        }
    }
}

@Composable
private fun MediaImagePreviewDialog(
    uriString: String,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(onClick = onDismiss)
        ) {
            AsyncImage(
                model = uriString,
                contentDescription = "Fullscreen image preview",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
            ) {
                Icon(Icons.Outlined.Close, contentDescription = "Close preview", tint = Color.White)
            }
        }
    }
}

@Composable
private fun MediaVideoPreviewDialog(
    uriString: String,
    onDismiss: () -> Unit
) {
    var playbackError by remember { mutableStateOf<String?>(null) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f))
        ) {
            if (playbackError == null) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            val controller = MediaController(ctx)
                            controller.setAnchorView(this)
                            setMediaController(controller)
                            setOnPreparedListener { mp ->
                                mp.isLooping = true
                                start()
                            }
                            setOnErrorListener { _, _, _ ->
                                playbackError = "Video play nahi ho paaya. Gallery me Save karke play karo."
                                true
                            }
                            setVideoURI(Uri.parse(uriString))
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .align(Alignment.Center)
                )
            } else {
                Text(
                    text = playbackError.orEmpty(),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
            ) {
                Icon(Icons.Outlined.Close, contentDescription = "Close video", tint = Color.White)
            }
        }
    }
}
