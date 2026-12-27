package com.lyra.ai.ui.screens.journal

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.data.JournalStore
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.components.ToggleRow
import com.lyra.ai.ui.components.YellowBadge
import com.lyra.ai.ui.theme.LyraThemeTokens
import kotlinx.coroutines.launch

@Composable
fun JournalScreen(
    journalStore: JournalStore,
    prefsRepo: PreferencesRepository,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val entries by journalStore.entriesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val prefs by prefsRepo.prefsFlow.collectAsStateWithLifecycle(initialValue = null)
    val palette = LyraThemeTokens.palette
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showAddDialog by remember { mutableStateOf(false) }
    var draftText by remember { mutableStateOf("") }
    var draftSource by remember { mutableStateOf("TEXT") }
    var timeInput by remember(prefs?.journalReminderTime) {
        mutableStateOf(prefs?.journalReminderTime ?: "21:00")
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                draftText = spoken
                draftSource = "VOICE"
                showAddDialog = true
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Journal",
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back",
            onLeftClick = onBack,
            rightContent = {
                RoundIconButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Add journal entry",
                    onClick = {
                        draftText = ""
                        draftSource = "TEXT"
                        showAddDialog = true
                    },
                    testTag = "journal_add_button"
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
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = palette.success, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Encrypted local journal · Backup me shamil hai", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
            }

            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedNeumorphicButton(
                        text = "Voice se likho",
                        leadingIcon = Icons.Rounded.Mic,
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Aaj ka din kaisa raha?")
                            }
                            runCatching { voiceLauncher.launch(intent) }
                        },
                        modifier = Modifier.weight(1f),
                        testTag = "journal_voice_button"
                    )
                    OutlinedNeumorphicButton(
                        text = "Text likho",
                        leadingIcon = Icons.Rounded.Add,
                        onClick = {
                            draftText = ""
                            draftSource = "TEXT"
                            showAddDialog = true
                        },
                        modifier = Modifier.weight(1f),
                        testTag = "journal_text_button"
                    )
                }
            }

            item {
                val enabled = prefs?.journalReminderEnabled ?: false
                ToggleRow(
                    title = "Daily reminder ($timeInput)",
                    subtitle = "Default off hai — ON karne par roz notification aayegi",
                    checked = enabled,
                    onCheckedChange = { checked ->
                        scope.launch {
                            prefsRepo.setJournalReminder(checked, timeInput)
                            if (checked) {
                                com.lyra.ai.core.journal.JournalReminderScheduler.schedule(context, timeInput)
                            } else {
                                com.lyra.ai.core.journal.JournalReminderScheduler.cancel(context)
                            }
                        }
                    },
                    icon = Icons.Outlined.NotificationsActive,
                    testTag = "journal_reminder_toggle"
                )
            }

            item { SectionHeader("ENTRIES (${entries.size})") }

            if (entries.isEmpty()) {
                item {
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 18.dp) {
                        Text(
                            "Abhi koi entry nahi hai. Voice ya Text button dabake aaj ka pehla note likho.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                }
            } else {
                items(entries, key = { it.id }) { entry ->
                    NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(entry.dateKey, style = MaterialTheme.typography.labelLarge, color = palette.accentEnd)
                                    YellowBadge(entry.source)
                                }
                                Text(entry.content, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
                            }
                            IconButton(onClick = { scope.launch { journalStore.deleteEntry(entry.id) } }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete entry", tint = palette.error, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = palette.cardSurface,
            title = { Text("Aaj ka Journal", color = palette.textPrimary) },
            text = {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    placeholder = { Text("Kaisa raha aaj ka din?") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth().testTag("journal_editor_input")
                )
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel", color = palette.textSecondary) } },
            confirmButton = {
                TextButton(
                    enabled = draftText.isNotBlank(),
                    onClick = {
                        val txt = draftText
                        val src = draftSource
                        scope.launch { journalStore.addEntry(txt, src) }
                        showAddDialog = false
                    }
                ) {
                    Text("Save", color = palette.accentEnd, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}
