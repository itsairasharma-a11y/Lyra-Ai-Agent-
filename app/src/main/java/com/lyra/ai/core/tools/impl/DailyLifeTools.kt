package com.lyra.ai.core.tools.impl

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.view.KeyEvent
import com.lyra.ai.core.data.JournalStore
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult
import com.lyra.ai.core.touchguard.TouchGuardService

class PlayMusicTool(
    private val prefsRepo: PreferencesRepository
) : LyraTool {
    override val name = "play_music"
    override val description = "Open user's preferred music app with a song/artist search (fallback YouTube search)."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("query", "Song or artist name")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val query = args["query"]?.trim().orEmpty()
        if (query.isEmpty()) return ToolResult(false, "Song ya artist ka naam missing hai.")
        val preferredPkg = prefsRepo.getSnapshot().preferredMusicApp.trim()

        val searchIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (preferredPkg.isNotBlank()) setPackage(preferredPkg)
        }

        val launched = runCatching {
            context.startActivity(searchIntent)
            true
        }.getOrDefault(false)

        if (launched) {
            return ToolResult(true, "Playing '$query' in ${preferredPkg.ifBlank { "music app" }}.")
        }

        // Fallback: YouTube search
        val ytIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

        return runCatching {
            context.startActivity(ytIntent)
            ToolResult(true, "Music app nahi mila, YouTube pe '$query' search khola.")
        }.getOrElse {
            ToolResult(false, "Music app ya browser khul nahi paaya.")
        }
    }
}

class MediaControlTool : LyraTool {
    override val name = "media_control"
    override val description = "Control playback using media key events: pause, resume, play, next, previous."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("action", "One of: pause, resume, play, next, previous")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val action = args["action"]?.trim()?.lowercase().orEmpty()
        val keyCode = when (action) {
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "resume", "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev", "back" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return ToolResult(false, "Invalid action: $action (use pause/resume/next/previous)")
        }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return ToolResult(true, "Media action sent: $action")
    }
}

class JournalAddTool(
    private val journalStore: JournalStore
) : LyraTool {
    override val name = "journal_add"
    override val description = "Add an encrypted entry to the user's daily journal."
    override val category = ToolCategory.MEMORY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("text", "Journal entry text"),
        ToolParameter("source", "TEXT or VOICE", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val text = args["text"]?.trim().orEmpty()
        if (text.isEmpty()) return ToolResult(false, "Journal text khaali hai.")
        val source = if (args["source"]?.equals("VOICE", ignoreCase = true) == true) "VOICE" else "TEXT"
        journalStore.addEntry(text, source)
        return ToolResult(true, "Journal entry encrypted save ho gayi.")
    }
}

class JournalReadTool(
    private val journalStore: JournalStore
) : LyraTool {
    override val name = "journal_read"
    override val description = "Read encrypted journal entries for a given date (YYYY-MM-DD, defaults to today)."
    override val category = ToolCategory.MEMORY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("date", "YYYY-MM-DD", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val dateKey = args["date"]?.trim().orEmpty().ifBlank { JournalStore.todayKey() }
        val entries = journalStore.readByDate(dateKey)
        if (entries.isEmpty()) return ToolResult(true, "$dateKey ko koi journal entry nahi hai.")
        val out = entries.joinToString("\n") { "- [${it.source}] ${it.content}" }
        return ToolResult(true, "${entries.size} journal entries ($dateKey)", out)
    }
}

class DraftEmailTool : LyraTool {
    override val name = "draft_email"
    override val description = "Draft an email in the user's mail app (mailto: intent). User taps Send."
    override val category = ToolCategory.COMMUNICATION
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("to", "Recipient email address"),
        ToolParameter("subject", "Email subject"),
        ToolParameter("body", "Email body text")
    )

    override fun previewAction(args: Map<String, String>): String =
        "Draft Email\nTo: ${args["to"].orEmpty()}\nSubject: ${args["subject"].orEmpty()}\n\n${args["body"].orEmpty()}"

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val to = args["to"]?.trim().orEmpty()
        val subject = args["subject"]?.trim().orEmpty()
        val body = args["body"]?.trim().orEmpty()
        if (to.isEmpty()) return ToolResult(false, "Recipient email missing hai.")

        val uri = Uri.parse(
            "mailto:${Uri.encode(to)}?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
        )
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolResult(true, "Email draft mail app me khol diya — Send tum dabana.")
        }.getOrElse {
            ToolResult(false, "Koi email app nahi mila.")
        }
    }
}

class TouchGuardTool : LyraTool {
    override val name = "touch_guard_control"
    override val description = "Arm or disarm Touch Guard ('on'/'off')."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("enabled", "true/on or false/off")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val raw = args["enabled"]?.trim()?.lowercase().orEmpty()
        val enable = raw in setOf("true", "on", "arm", "chalu", "1")
        if (enable) {
            TouchGuardService.arm(context)
            return ToolResult(true, "Touch Guard arm kar diya.")
        } else {
            TouchGuardService.disarm(context)
            return ToolResult(true, "Touch Guard band kar diya.")
        }
    }
}
