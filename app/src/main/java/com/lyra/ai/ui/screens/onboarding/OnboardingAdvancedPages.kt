package com.lyra.ai.ui.screens.onboarding

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lyra.ai.core.accessibility.LyraAccessibilityService
import com.lyra.ai.core.shizuku.GrantStepResult
import com.lyra.ai.core.shizuku.ShizukuBridge
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.ui.components.GradientButton
import com.lyra.ai.ui.components.IconTile
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.theme.LyraErrorRed
import com.lyra.ai.ui.theme.LyraSuccessGreen
import com.lyra.ai.ui.theme.LyraYellowBadge
import rikka.shizuku.Shizuku

@Composable
fun ShizukuOnboardingPage(
    state: OnboardingUiState,
    shizukuBridge: ShizukuBridge,
    onRefreshStatus: () -> Unit,
    onGrantAll: () -> Unit,
    onNext: () -> Unit
) {
    LifecycleResumeEffect(Unit) {
        onRefreshStatus()
        onPauseOrDispose {}
    }

    DisposableEffect(Unit) {
        val listener = Shizuku.OnRequestPermissionResultListener { _, _ ->
            onRefreshStatus()
        }
        runCatching { Shizuku.addRequestPermissionResultListener(listener) }
        onDispose {
            runCatching { Shizuku.removeRequestPermissionResultListener(listener) }
        }
    }

    val status = state.shizukuStatus

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Shizuku (Optional)", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        Text(
            text = "Shizuku se bina root ek tap me saari permissions mil jaati hain. Iske bina bhi LYRA normal chalegi.",
            style = MaterialTheme.typography.bodyLarge,
            color = Color(0xFFB4C5F0)
        )

        CheckStatusCard("Shizuku installed", "moe.shizuku.privileged.api", status.installed)
        CheckStatusCard("Shizuku running", "Binder active", status.running)
        CheckStatusCard("Permission granted", "LYRA authorized", status.permissionGranted)

        if (!status.running && status.installed) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LyraYellowBadge.copy(alpha = 0.16f))
                    .border(1.dp, LyraYellowBadge.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .padding(12.dp)
            ) {
                Text(
                    text = "Reboot ke baad Shizuku band ho jaata hai. Shizuku app kholke Wireless Debugging se start karo.",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            OutlinedNeumorphicButton(
                text = "Open Shizuku app",
                leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                onClick = { shizukuBridge.openShizukuApp() },
                modifier = Modifier.fillMaxWidth()
            )
        } else if (status.running && !status.permissionGranted) {
            OutlinedNeumorphicButton(
                text = "Shizuku permission mango",
                leadingIcon = Icons.Outlined.Shield,
                onClick = { shizukuBridge.requestPermission() },
                modifier = Modifier.fillMaxWidth(),
                testTag = "shizuku_request_perm_button"
            )
        }

        GradientButton(
            text = if (state.isGrantingShizuku) "Permissions de rahe hain..." else "Shizuku se sab permissions do",
            enabled = status.running && status.permissionGranted && !state.isGrantingShizuku,
            onClick = onGrantAll,
            modifier = Modifier.fillMaxWidth(),
            testTag = "shizuku_grant_all_button"
        )

        if (state.isGrantingShizuku) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF5AB0FF))
                Text("Running grant templates...", color = Color(0xFFB4C5F0), style = MaterialTheme.typography.bodyMedium)
            }
        }

        state.shizukuGrantResults.forEach { res: GrantStepResult ->
            NeumorphicCard(cornerRadius = 14.dp, contentPadding = 12.dp, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (res.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = if (res.ok) LyraSuccessGreen else LyraErrorRed,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(res.title, color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (res.ok) "Done" else "Failed: ${res.message}",
                            color = if (res.ok) LyraSuccessGreen else Color(0xFFFFC5CC),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }

        OutlinedNeumorphicButton(
            text = "Skip / Aage badho",
            onClick = onNext,
            modifier = Modifier.fillMaxWidth(),
            testTag = "shizuku_skip_button"
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
fun SpecialAccessOnboardingPage(
    onNext: () -> Unit
) {
    val context = LocalContext.current
    var batteryDone by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    var assistantDone by remember { mutableStateOf(isDefaultAssistant(context)) }
    var overlayDone by remember { mutableStateOf(canDrawOverlays(context)) }
    var accessibilityDone by remember {
        mutableStateOf(
            LyraAccessibilityService.isConnected() || LyraAccessibilityService.isEnabledInSettings(context)
        )
    }

    var roleLaunchMs by remember { mutableStateOf(0L) }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val elapsed = System.currentTimeMillis() - roleLaunchMs
        roleLaunchMs = 0L
        assistantDone = isDefaultAssistant(context)
        if (!assistantDone && elapsed in 1..450L) {
            runCatching { context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
                .onFailure {
                    runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                }
        }
    }

    LifecycleResumeEffect(Unit) {
        batteryDone = isIgnoringBatteryOptimizations(context)
        assistantDone = isDefaultAssistant(context)
        overlayDone = canDrawOverlays(context)
        accessibilityDone = LyraAccessibilityService.isConnected() || LyraAccessibilityService.isEnabledInSettings(context)
        onPauseOrDispose {}
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Special access", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        Text(
            text = "Background reliability, rainbow glow overlay, aur screen reading/touch control ke liye ye permissions enable kar sakte ho.",
            style = MaterialTheme.typography.bodyLarge,
            color = Color(0xFFB4C5F0)
        )

        NeumorphicCard(
            modifier = Modifier.fillMaxWidth().testTag("special_battery_row"),
            onClick = {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                runCatching { context.startActivity(intent) }.onFailure {
                    runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                }
            }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(icon = Icons.Outlined.BatteryChargingFull, selected = false)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Battery exemption", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text("Background me LYRA ko band hone se roke", color = Color(0xFF9EB0E0), style = MaterialTheme.typography.bodyMedium)
                }
                StatusChip(done = batteryDone)
            }
        }

        NeumorphicCard(
            modifier = Modifier.fillMaxWidth().testTag("special_assistant_row"),
            onClick = {
                var launched = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val rm = context.getSystemService(RoleManager::class.java)
                    if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) && !rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                        roleLaunchMs = System.currentTimeMillis()
                        launched = runCatching {
                            roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
                        }.isSuccess
                        if (!launched) roleLaunchMs = 0L
                    }
                }
                if (!launched) {
                    runCatching { context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
                        .onFailure {
                            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                        }
                }
            }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(icon = Icons.Outlined.Psychology, selected = false)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Default digital assistant", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text("System picker me LYRA choose karo", color = Color(0xFF9EB0E0), style = MaterialTheme.typography.bodyMedium)
                }
                StatusChip(done = assistantDone)
            }
        }

        NeumorphicCard(
            modifier = Modifier.fillMaxWidth().testTag("special_overlay_row"),
            onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    runCatching { context.startActivity(intent) }.onFailure {
                        runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
                    }
                }
            }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(icon = Icons.Outlined.Layers, selected = false)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Display over other apps", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text("Doosre apps ke upar rainbow glow overlay ke liye", color = Color(0xFF9EB0E0), style = MaterialTheme.typography.bodyMedium)
                }
                StatusChip(done = overlayDone)
            }
        }

        NeumorphicCard(
            modifier = Modifier.fillMaxWidth().testTag("special_accessibility_row"),
            onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(icon = Icons.Outlined.AccessibilityNew, selected = false)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Accessibility", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                            "Screen reading/control · Blocked ho to App Info → Allow restricted settings"
                        else
                            "Screen reading aur touch control ke liye",
                        color = Color(0xFF9EB0E0),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                StatusChip(done = accessibilityDone)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        GradientButton(
            text = "Aage badho",
            onClick = onNext,
            modifier = Modifier.fillMaxWidth(),
            testTag = "special_access_next_button"
        )
    }
}

@Composable
fun TermuxOnboardingPage(
    state: OnboardingUiState,
    termuxBridge: TermuxBridge,
    onRefreshStatus: () -> Unit,
    onRunSelfTest: () -> Unit,
    onFinish: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        onRefreshStatus()
        onPauseOrDispose {}
    }

    val status = state.termuxStatus
    val externalAppsOk = status.lastSelfTest?.ok == true

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Termux (Optional)", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        Text(
            text = "Terminal aur coding assistant ke liye Termux aur Termux:API F-Droid/GitHub se install karo.",
            style = MaterialTheme.typography.bodyLarge,
            color = Color(0xFFB4C5F0)
        )

        CheckStatusCard("Termux installed", "com.termux (F-Droid / GitHub)", status.termuxInstalled)
        CheckStatusCard("Termux:API installed", "com.termux.api", status.termuxApiInstalled)
        CheckStatusCard("RUN_COMMAND permission", "App Info ya Shizuku se allow karo", status.hasRunCommandPermission)
        CheckStatusCard("allow-external-apps working", status.lastSelfTest?.message ?: "Test dabao check karne ke liye", externalAppsOk)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedNeumorphicButton(
                text = if (copied) "Copied!" else "Copy setup command",
                leadingIcon = Icons.Outlined.ContentCopy,
                onClick = {
                    clipboard.setText(AnnotatedString(TermuxBridge.SETUP_COMMAND))
                    copied = true
                },
                modifier = Modifier.weight(1f),
                testTag = "wizard_termux_copy_button"
            )
            OutlinedNeumorphicButton(
                text = "Open Termux",
                leadingIcon = Icons.Outlined.Terminal,
                onClick = { termuxBridge.openTermuxApp() },
                testTag = "wizard_termux_open_button"
            )
        }

        OutlinedNeumorphicButton(
            text = if (state.isTestingTermux) "Testing..." else "Test",
            enabled = !state.isTestingTermux,
            onClick = onRunSelfTest,
            modifier = Modifier.fillMaxWidth(),
            testTag = "wizard_termux_test_button"
        )

        GradientButton(
            text = "Finish",
            onClick = onFinish,
            modifier = Modifier.fillMaxWidth(),
            testTag = "onboarding_finish_button"
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun CheckStatusCard(title: String, subtitle: String, ok: Boolean) {
    NeumorphicCard(cornerRadius = 16.dp, contentPadding = 12.dp, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = if (ok) LyraSuccessGreen else LyraYellowBadge,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, color = Color(0xFF9EB0E0), style = MaterialTheme.typography.bodyMedium)
            }
            StatusChip(done = ok)
        }
    }
}

@Composable
private fun StatusChip(done: Boolean) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background((if (done) LyraSuccessGreen else LyraYellowBadge).copy(alpha = 0.2f))
            .border(1.dp, (if (done) LyraSuccessGreen else LyraYellowBadge).copy(alpha = 0.7f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = if (done) "Done" else "Pending",
            color = if (done) LyraSuccessGreen else LyraYellowBadge,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        pm.isIgnoringBatteryOptimizations(context.packageName)
    } else true
}

private fun isDefaultAssistant(context: Context): Boolean {
    val heldByRole = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val rm = context.getSystemService(RoleManager::class.java)
        runCatching { rm?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true }.getOrDefault(false)
    } else false
    if (heldByRole) return true
    val pkg = context.packageName
    val assistantSetting = runCatching {
        Settings.Secure.getString(context.contentResolver, "assistant")
    }.getOrNull().orEmpty()
    val voiceSetting = runCatching {
        Settings.Secure.getString(context.contentResolver, "voice_interaction_service")
    }.getOrNull().orEmpty()
    return assistantSetting.startsWith("$pkg/") || voiceSetting.startsWith("$pkg/")
}

private fun canDrawOverlays(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true
