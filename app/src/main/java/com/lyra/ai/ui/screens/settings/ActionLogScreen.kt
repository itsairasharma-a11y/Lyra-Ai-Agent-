package com.lyra.ai.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.tools.SafetyGate
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.components.YellowBadge
import com.lyra.ai.ui.theme.LyraThemeTokens
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ActionLogScreen(
    safetyGate: SafetyGate,
    onBack: () -> Unit
) {
    val logs by safetyGate.actionLogsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val palette = LyraThemeTokens.palette
    val scope = rememberCoroutineScope()
    val df = remember { SimpleDateFormat("d MMM, HH:mm:ss", Locale.getDefault()) }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Action log",
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back",
            onLeftClick = onBack,
            rightContent = {
                if (logs.isNotEmpty()) {
                    RoundIconButton(
                        icon = Icons.Outlined.DeleteOutline,
                        contentDescription = "Clear action log",
                        onClick = { scope.launch { safetyGate.clearLogs() } }
                    )
                }
            }
        )

        if (logs.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Outlined.History, contentDescription = null, tint = palette.accentEnd)
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Abhi tak koi tool action record nahi hua.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.textSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 620.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(logs, key = { it.id }) { log ->
                    NeumorphicCard(cornerRadius = 18.dp, contentPadding = 14.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = log.toolName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.textPrimary
                                )
                                YellowBadge(
                                    text = if (log.executionMode == "FOREGROUND_UI") "UI · ${log.decision}" else "BG · ${log.decision}"
                                )
                            }
                            Text(
                                text = log.summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary
                            )
                            Text(
                                text = "${df.format(Date(log.timestamp))} · ${log.riskLevel}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = when (log.decision) {
                                    "CANCELLED", "FAILED" -> palette.error
                                    "APPROVED" -> palette.success
                                    else -> palette.textSecondary
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
