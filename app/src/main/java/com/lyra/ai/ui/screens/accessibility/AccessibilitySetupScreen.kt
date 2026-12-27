package com.lyra.ai.ui.screens.accessibility

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lyra.ai.core.accessibility.LyraAccessibilityService
import com.lyra.ai.core.accessibility.ScreenControllerRouter
import com.lyra.ai.ui.components.GradientButton
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.theme.LyraThemeTokens
import kotlinx.coroutines.launch

@Composable
fun AccessibilitySetupScreen(
    router: ScreenControllerRouter,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val palette = LyraThemeTokens.palette
    val scope = rememberCoroutineScope()

    var enabledInSettings by remember { mutableStateOf(LyraAccessibilityService.isEnabledInSettings(context)) }
    var serviceConnected by remember { mutableStateOf(LyraAccessibilityService.isConnected()) }
    var shizukuAvailable by remember { mutableStateOf(router.shizuku.isAvailable()) }
    var testOutput by remember { mutableStateOf<String?>(null) }

    LifecycleResumeEffect(Unit) {
        enabledInSettings = LyraAccessibilityService.isEnabledInSettings(context)
        serviceConnected = LyraAccessibilityService.isConnected()
        shizukuAvailable = router.shizuku.isAvailable()
        onPauseOrDispose {}
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Accessibility Setup",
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
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (serviceConnected) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (serviceConnected) palette.success else palette.yellowBadge,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (serviceConnected) "Accessibility Active" else "Accessibility Band Hai",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary
                            )
                        }
                        Text(
                            text = when {
                                serviceConnected -> "LYRA screen padh sakti hai aur approval ke baad tap/scroll/type kar sakti hai."
                                enabledInSettings -> "Settings me on hai, service connect hone ka intezaar hai. Ek baar off/on karo."
                                shizukuAvailable -> "Accessibility off hai, lekin Shizuku fallback backend ready hai."
                                else -> "Screen reading aur touch control ke liye LYRA Accessibility Service enable karo."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, tint = palette.success, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Password fields aur secure screens (FLAG_SECURE) kabhi read ya bypass nahi hote.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }

            item {
                GradientButton(
                    text = "Open Accessibility Settings",
                    leadingIcon = Icons.Outlined.AccessibilityNew,
                    onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "open_accessibility_settings_button"
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                item { SectionHeader("ANDROID 13+ RESTRICTED SETTINGS HELP") }
                item {
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Agar toggle greyed out / blocked dikhe:", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text("1. Neeche 'Open App Info' tap karo.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            Text("2. Top-right 3-dot menu (⋮) tap karo → 'Allow restricted settings'.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            Text("3. Wapas Accessibility Settings kholo aur LYRA AI ON karo.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            Spacer(modifier = Modifier.height(4.dp))
                            OutlinedNeumorphicButton(
                                text = "Open App Info",
                                leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                                onClick = {
                                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    runCatching { context.startActivity(intent) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "open_app_info_restricted_button"
                            )
                        }
                    }
                }
            }

            item { SectionHeader("QUICK SELF-CHECK") }
            item {
                OutlinedNeumorphicButton(
                    text = "Test current screen read",
                    onClick = {
                        scope.launch {
                            val ctrl = router.activeController()
                            if (ctrl == null) {
                                testOutput = "Koi backend ready nahi hai (Accessibility ya Shizuku ON karo)."
                            } else {
                                val snap = ctrl.readScreen()
                                testOutput = buildString {
                                    appendLine("Backend: ${snap.backendUsed}")
                                    if (snap.packageName.isNotBlank()) appendLine("App: ${snap.packageName}")
                                    if (snap.note.isNotBlank()) appendLine(snap.note)
                                    append(snap.textSummary.take(400).ifBlank { "(Node text khaali — screenshot vision fallback ready)" })
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "test_read_screen_button"
                )
            }
            if (testOutput != null) {
                item {
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Text(testOutput.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}
