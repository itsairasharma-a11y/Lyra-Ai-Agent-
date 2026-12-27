package com.lyra.ai.ui.screens.touchguard

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.rememberAsyncImagePainter
import com.lyra.ai.core.data.db.LyraDao
import com.lyra.ai.core.touchguard.TouchGuardService
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.components.ToggleRow
import com.lyra.ai.ui.components.YellowBadge
import com.lyra.ai.ui.theme.LyraThemeTokens
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TouchGuardScreen(
    dao: LyraDao,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val palette = LyraThemeTokens.palette
    val scope = rememberCoroutineScope()
    val status by TouchGuardService.status.collectAsStateWithLifecycle()
    val logs by dao.observeTouchGuardLogs().collectAsStateWithLifecycle(initialValue = emptyList())
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm:ss a", Locale.getDefault()) }

    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val camLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCamera = granted
        if (granted) TouchGuardService.arm(context)
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Touch Guard",
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back",
            onLeftClick = onBack,
            rightContent = {
                RoundIconButton(
                    icon = Icons.Outlined.DeleteOutline,
                    contentDescription = "Clear Touch Guard logs",
                    onClick = { scope.launch { dao.clearTouchGuardLogs() } },
                    testTag = "touch_guard_clear_logs"
                )
            }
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
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Touch Guard", style = MaterialTheme.typography.headlineSmall, color = palette.textPrimary)
                        Text("Tum paas na ho tab phone pe nazar rakhta hai", style = MaterialTheme.typography.bodyLarge, color = palette.textSecondary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, tint = palette.success, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Photos sirf device ke private storage me rehti hain. Kahin upload nahi hoti.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        }
                    }
                }
            }

            item {
                ToggleRow(
                    title = "Touch Guard chalu karo",
                    subtitle = if (status.armed) {
                        if (status.alarmActive) "ALARM ACTIVE! Unlock karke band karo."
                        else if (status.graceRemainingSec > 0) "Grace period: ${status.graceRemainingSec}s"
                        else "Armed — screen on, motion ya charger unplug par 10s grace timer"
                    } else {
                        "Default off hai. Arm karne par front-camera foreground service chalegi."
                    },
                    checked = status.armed,
                    onCheckedChange = { wantArmed ->
                        if (wantArmed) {
                            if (hasCamera) TouchGuardService.arm(context)
                            else camLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            TouchGuardService.disarm(context)
                        }
                    },
                    icon = Icons.Outlined.Shield,
                    testTag = "touch_guard_arm_toggle"
                )
            }

            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    Text(
                        text = "Tip: Pehli baar setup ke baad tum bol sakte ho \"touch guard on karo\" ya \"touch guard band karo\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
            }

            item { SectionHeader("ACTIVITY LOG (${logs.size})") }

            if (logs.isEmpty()) {
                item {
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                        Text("Koi alert event abhi record nahi hua.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                    }
                }
            } else {
                items(logs, key = { it.id }) { log ->
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val file = log.photoPath?.let { File(it) }
                            if (file != null && file.exists()) {
                                Image(
                                    painter = rememberAsyncImagePainter(file),
                                    contentDescription = "Captured Touch Guard photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(14.dp))
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(log.triggerType, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                    YellowBadge(log.outcome)
                                }
                                Text(fmt.format(Date(log.timestamp)), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            }
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }
}
