package com.lyra.ai.ui.screens.onboarding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.ui.components.GradientButton
import com.lyra.ai.ui.components.IconTile
import com.lyra.ai.ui.components.LyraOrb
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OrbitFeature
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.components.StarfieldBackground
import com.lyra.ai.ui.theme.LyraBlueEnd
import com.lyra.ai.ui.theme.LyraBlueStart
import com.lyra.ai.ui.theme.LyraErrorRed
import com.lyra.ai.ui.theme.LyraSuccessGreen
import com.lyra.ai.core.voice.LiveNarrationPlayer
import com.lyra.ai.ui.theme.LyraYellowBadge

@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel,
    onFinished: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val narrationPlayer = remember { LiveNarrationPlayer(context.applicationContext) }
    val narrationStatus by narrationPlayer.status.collectAsStateWithLifecycle()

    DisposableEffect(Unit) {
        onDispose {
            narrationPlayer.shutdown()
        }
    }

    LaunchedEffect(state.currentPage, state.narrationMuted, state.savedKeyMasked) {
        if (state.narrationMuted) {
            narrationPlayer.stop()
            return@LaunchedEffect
        }
        val narration = when (state.currentPage) {
            0 -> "Namaste! Main hoon LYRA. Roshni ko chhuo aur shuru karte hain."
            1 -> "Ab mera dimaag jodte hain, Google Gemini. Uski ek muft chaabi chahiye."
            2 -> "Ek tap me zaroori permissions de do. Sirf microphone zaroori hai."
            3 -> "Shizuku optional hai — isse ek tap me special permissions mil sakti hain."
            4 -> "Special access se LYRA background me reliable chalti hai."
            else -> "Termux setup optional hai — coding aur terminal ke liye."
        }
        val voice = state.narrationVoice
        narrationPlayer.speak(
            text = narration,
            apiKey = viewModel.getGeminiKeyForNarration(),
            preferredModelId = voice.liveVoiceModelId,
            voiceName = voice.voiceName,
            style = voice.voiceStyle,
            speakingSpeed = voice.speakingSpeed,
            affectiveVoice = voice.affectiveVoice,
            language = voice.language
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        StarfieldBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = { viewModel.skipOnboarding(onFinished) },
                    modifier = Modifier.testTag("onboarding_skip_button")
                ) {
                    Text("Chhodo", color = Color(0xFFD5E3FF), style = MaterialTheme.typography.labelLarge)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!state.narrationMuted) {
                        val isLive = narrationStatus.sourceLabel.startsWith("Live") ||
                            narrationStatus.sourceLabel.startsWith("Gemini Live")
                        val badgeColor = when {
                            narrationStatus.isLoading -> LyraBlueEnd
                            isLive -> LyraSuccessGreen
                            else -> Color(0xFF9EB0E0)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(badgeColor.copy(alpha = 0.16f))
                                .border(1.dp, badgeColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                .testTag("onboarding_voice_source_badge")
                        ) {
                            Text(
                                text = when {
                                    narrationStatus.isLoading -> "Connecting Live..."
                                    isLive -> "● ${narrationStatus.sourceLabel}"
                                    else -> "Device TTS"
                                },
                                color = badgeColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                    RoundIconButton(
                        icon = if (state.narrationMuted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                        contentDescription = if (state.narrationMuted) "Unmute narration" else "Mute narration",
                        onClick = viewModel::toggleMuteNarration,
                        tint = Color.White,
                        testTag = "onboarding_mute_button"
                    )
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth().widthIn(max = 560.dp)) {
                AnimatedContent(
                    targetState = state.currentPage,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "onboarding_pages"
                ) { page ->
                    when (page) {
                        0 -> OrbIntroPage(
                            isBurst = state.orbBurst,
                            onBurst = viewModel::triggerOrbBurst,
                            onNext = { viewModel.setPage(1) }
                        )
                        1 -> GeminiKeyPage(
                            state = state,
                            onKeyChange = viewModel::updateApiKeyInput,
                            onTest = viewModel::testAndValidateKey,
                            onSaveAndNext = viewModel::saveKeyAndProceed,
                            onAlreadyAdded = { viewModel.setPage(2) },
                            onSkipStep = { viewModel.setPage(2) }
                        )
                        2 -> PermissionsPage(
                            userName = state.userName,
                            onNameChange = viewModel::updateUserName,
                            onNext = { viewModel.setPage(3) }
                        )
                        3 -> ShizukuOnboardingPage(
                            state = state,
                            shizukuBridge = viewModel.shizukuBridge,
                            onRefreshStatus = viewModel::refreshShizukuStatus,
                            onGrantAll = viewModel::runShizukuGrantAll,
                            onNext = { viewModel.setPage(4) }
                        )
                        4 -> SpecialAccessOnboardingPage(
                            onNext = { viewModel.setPage(5) }
                        )
                        else -> TermuxOnboardingPage(
                            state = state,
                            termuxBridge = viewModel.termuxBridge,
                            onRefreshStatus = viewModel::refreshTermuxStatus,
                            onRunSelfTest = viewModel::runTermuxSelfTest,
                            onFinish = { viewModel.completeOnboarding(onFinished) }
                        )
                    }
                }
            }

            // 6 page dots (active glows yellow)
            Row(
                modifier = Modifier.padding(bottom = 22.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(OnboardingViewModel.TOTAL_PAGES) { index ->
                    val active = state.currentPage == index
                    Box(
                        modifier = Modifier
                            .size(if (active) 12.dp else 8.dp)
                            .then(
                                if (active) Modifier.shadow(8.dp, CircleShape, ambientColor = LyraYellowBadge, spotColor = LyraYellowBadge)
                                else Modifier
                            )
                            .clip(CircleShape)
                            .background(if (active) LyraYellowBadge else Color.White.copy(alpha = 0.28f))
                    )
                }
            }
        }
    }
}

@Composable
private fun OrbIntroPage(
    isBurst: Boolean,
    onBurst: () -> Unit,
    onNext: () -> Unit
) {
    val phase1BFeatures = remember {
        listOf(
            OrbitFeature("Chat", Icons.Outlined.ChatBubbleOutline),
            OrbitFeature("Yaadein", Icons.Outlined.Psychology),
            OrbitFeature("Tools", Icons.Outlined.Bolt),
            OrbitFeature("Terminal", Icons.Outlined.Terminal),
            OrbitFeature("Shizuku", Icons.Outlined.Shield)
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            LyraOrb(
                size = 290.dp,
                isBurst = isBurst,
                orbitFeatures = phase1BFeatures,
                contentDescription = "Touch glowing LYRA orb",
                onClick = onBurst,
                modifier = Modifier.testTag("onboarding_orb")
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 16.dp)) {
            Text(
                text = if (isBurst) "Main hoon LYRA ✨" else "Roshni ko chhuo",
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (isBurst) "Multi-task tools, Termux, Shizuku, Yaadein aur Chat taiyaar hai."
                else "Shuru karne ke liye chamakte hue gole par tap karo",
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFFB4C5F0),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(20.dp))
            AnimatedVisibility(visible = isBurst) {
                GradientButton(
                    text = "Aage badho",
                    onClick = onNext,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "onboarding_page1_next"
                )
            }
            if (!isBurst) Spacer(modifier = Modifier.height(52.dp))
        }
    }
}

@Composable
private fun GeminiKeyPage(
    state: OnboardingUiState,
    onKeyChange: (String) -> Unit,
    onTest: () -> Unit,
    onSaveAndNext: () -> Unit,
    onAlreadyAdded: () -> Unit,
    onSkipStep: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showKey by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Ab mera dimaag jodte hain: Google Gemini. Uski ek muft chaabi chahiye.", style = MaterialTheme.typography.headlineMedium, color = Color.White)

        val steps = listOf(
            "Tap \"Free key lo\", Google AI Studio khulega.",
            "Apne Google account se sign in karo.",
            "\"Create API key\" tap karo, koi bhi project chuno, Copy dabao.",
            "Wapas aao aur \"Paste karo\" par tap karo."
        )
        NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                steps.forEachIndexed { idx, step ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(26.dp).clip(CircleShape).border(1.5.dp, LyraYellowBadge, CircleShape), contentAlignment = Alignment.Center) {
                            Text("${idx + 1}", color = LyraYellowBadge, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(step, color = Color(0xFFE7EEFF), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        OutlinedNeumorphicButton(
            text = "Free key lo",
            leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
            onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) } },
            modifier = Modifier.fillMaxWidth(),
            testTag = "get_free_key_button"
        )

        OutlinedTextField(
            value = state.apiKeyInput,
            onValueChange = onKeyChange,
            placeholder = { Text("Apni key yahan daalo", color = Color(0xFF9EB0E0)) },
            leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null, tint = LyraBlueEnd) },
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, contentDescription = "Toggle key", tint = Color(0xFF9EB0E0))
                }
            },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedBorderColor = LyraBlueStart, unfocusedBorderColor = Color(0xFF3A4A85),
                focusedContainerColor = Color(0xFF141B3B), unfocusedContainerColor = Color(0xFF141B3B)
            ),
            modifier = Modifier.fillMaxWidth().testTag("gemini_key_input")
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedNeumorphicButton(
                text = "Paste karo", leadingIcon = Icons.Outlined.Key,
                onClick = { clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let(onKeyChange) },
                modifier = Modifier.weight(1f), testTag = "paste_key_button"
            )
            OutlinedNeumorphicButton(
                text = if (state.isTestingKey) "Testing..." else "Test",
                enabled = !state.isTestingKey && state.apiKeyInput.isNotBlank(),
                onClick = onTest, modifier = Modifier.weight(0.85f), testTag = "test_key_button"
            )
        }

        if (state.isTestingKey) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = LyraBlueEnd)
                Text("Gemini se connection check ho raha hai...", color = Color(0xFF9EB0E0), style = MaterialTheme.typography.bodyMedium)
            }
        } else if (state.keyTestMessage != null) {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background((if (state.keyTestPassed) LyraSuccessGreen else LyraErrorRed).copy(alpha = 0.16f)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(if (state.keyTestPassed) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, contentDescription = null, tint = if (state.keyTestPassed) LyraSuccessGreen else LyraErrorRed, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(state.keyTestMessage, color = if (state.keyTestPassed) Color(0xFFC8FFE0) else Color(0xFFFFD3D8), style = MaterialTheme.typography.bodyMedium)
            }
        }

        GradientButton(
            text = "Save karke aage badho",
            enabled = !state.isTestingKey && (state.apiKeyInput.isNotBlank() || state.savedKeyMasked != null),
            onClick = onSaveAndNext,
            modifier = Modifier.fillMaxWidth(),
            testTag = "save_key_continue_button"
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "Maine key pehle hi daal di hai",
                color = if (state.savedKeyMasked != null) LyraBlueEnd else Color(0xFF8193C4),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = state.savedKeyMasked != null, onClick = onAlreadyAdded).padding(vertical = 8.dp, horizontal = 4.dp)
            )
            Text(
                text = "Abhi skip karo", color = Color(0xFFB4C5F0), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onSkipStep).padding(vertical = 8.dp, horizontal = 4.dp)
            )
        }

        Text("Key free hai. Ye encrypted rehti hai aur sirf tumhare liye LYRA chalane me use hoti hai.", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF8CA0D4), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
    }
}

private data class PermissionEntry(val permission: String, val title: String, val reason: String, val icon: ImageVector)

@Composable
private fun PermissionsPage(
    userName: String,
    onNameChange: (String) -> Unit,
    onNext: () -> Unit
) {
    val context = LocalContext.current
    val entries = remember {
        buildList {
            add(PermissionEntry(Manifest.permission.RECORD_AUDIO, "Microphone", "Taaki tum LYRA se baat kar sako", Icons.Outlined.Mic))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(PermissionEntry(Manifest.permission.POST_NOTIFICATIONS, "Notifications", "Reminders aur task results ke liye", Icons.Outlined.Notifications))
            }
            add(PermissionEntry(Manifest.permission.CAMERA, "Camera", "Scan, live frame aur Touch Guard ke liye", Icons.Outlined.CameraAlt))
            add(PermissionEntry(Manifest.permission.READ_CONTACTS, "Contacts", "Taaki sirf naam kaafi ho — number wo khud dhoondh legi", Icons.Outlined.Contacts))
            add(PermissionEntry(Manifest.permission.CALL_PHONE, "Phone calls", "Approval ke baad call start karne ke liye", Icons.Outlined.Call))
        }
    }

    var grantedMap by remember {
        mutableStateOf(entries.associate { it.permission to (ContextCompat.checkSelfPermission(context, it.permission) == PackageManager.PERMISSION_GRANTED) })
    }
    val multiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        grantedMap = grantedMap.toMutableMap().apply { res.forEach { (k, v) -> this[k] = v } }
    }
    val singleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        grantedMap = entries.associate { it.permission to (ContextCompat.checkSelfPermission(context, it.permission) == PackageManager.PERMISSION_GRANTED) }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Permissions", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        Text("Ek tap — Android ek ek karke sab poochega. Sirf microphone zaroori hai, baaki se kaam ki banti hai.", style = MaterialTheme.typography.bodyLarge, color = Color(0xFFB4C5F0))

        OutlinedTextField(
            value = userName, onValueChange = onNameChange,
            label = { Text("Tumhara naam", color = Color(0xFF9EB0E0)) },
            placeholder = { Text("Jaise: Aarav", color = Color(0xFF7B8EC2)) },
            leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null, tint = LyraBlueEnd) },
            singleLine = true, shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedBorderColor = LyraBlueStart, unfocusedBorderColor = Color(0xFF3A4A85),
                focusedContainerColor = Color(0xFF141B3B), unfocusedContainerColor = Color(0xFF141B3B)
            ),
            modifier = Modifier.fillMaxWidth().testTag("onboarding_name_input")
        )

        entries.forEach { entry ->
            val granted = grantedMap[entry.permission] == true
            NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp, onClick = { if (!granted) singleLauncher.launch(entry.permission) }) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(icon = entry.icon, selected = false)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.title, style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Text(entry.reason, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF9EB0E0))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    if (granted) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Granted", tint = LyraSuccessGreen, modifier = Modifier.size(24.dp))
                    } else {
                        Box(
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(LyraYellowBadge.copy(alpha = 0.2f))
                                .border(1.dp, LyraYellowBadge.copy(alpha = 0.7f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp)
                        ) { Text("Baaki hai", color = LyraYellowBadge, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }

        GradientButton(
            text = "Sab allow karo",
            onClick = {
                val missing = entries.map { it.permission }.filter { grantedMap[it] != true }
                if (missing.isNotEmpty()) multiLauncher.launch(missing.toTypedArray())
            },
            modifier = Modifier.fillMaxWidth(), testTag = "allow_all_permissions_button"
        )
        OutlinedNeumorphicButton(text = "Aage badho", onClick = onNext, modifier = Modifier.fillMaxWidth(), testTag = "onboarding_page3_next")
        Spacer(modifier = Modifier.height(8.dp))
    }
}
