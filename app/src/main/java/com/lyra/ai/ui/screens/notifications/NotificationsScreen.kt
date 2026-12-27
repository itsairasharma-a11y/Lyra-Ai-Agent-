package com.lyra.ai.ui.screens.notifications

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.data.NotificationsStore
import com.lyra.ai.ui.components.IconTile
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
fun NotificationsScreen(
    notificationsStore: NotificationsStore,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val items by notificationsStore.notificationsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val palette = LyraThemeTokens.palette
    val scope = rememberCoroutineScope()
    val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())

    LaunchedEffect(Unit) {
        notificationsStore.markAllRead()
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Notifications",
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back",
            onLeftClick = onBack,
            rightContent = {
                RoundIconButton(
                    icon = Icons.Outlined.DeleteOutline,
                    contentDescription = "Clear notifications",
                    onClick = { scope.launch { notificationsStore.clearAll() } },
                    testTag = "notifications_clear_button"
                )
            }
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (items.isEmpty()) {
                item {
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 20.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Abhi koi notification nahi hai", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text("LYRA ke reminders, task results aur Touch Guard alerts yahan dikhenge.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        }
                    }
                }
            } else {
                items(items, key = { it.id }) { item ->
                    val icon = when (item.type) {
                        "TOUCH_GUARD" -> Icons.Outlined.Shield
                        "TASK" -> Icons.Outlined.Bolt
                        else -> Icons.Outlined.Notifications
                    }
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Row(verticalAlignment = Alignment.Top) {
                            IconTile(icon = icon, selected = false)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(item.title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, modifier = Modifier.weight(1f, fill = false))
                                    YellowBadge(item.type)
                                }
                                Text(item.body, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                                Text(fmt.format(Date(item.timestamp)), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary.copy(alpha = 0.8f))
                            }
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }
}
