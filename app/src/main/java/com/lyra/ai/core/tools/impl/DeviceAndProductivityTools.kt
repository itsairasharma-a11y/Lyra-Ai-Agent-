package com.lyra.ai.core.tools.impl

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.Settings
import com.lyra.ai.core.data.PersonalProductivityStore
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

// ---- DEVICE CONTROLS (Play-Policy compliant: no WRITE_SETTINGS or DND privileged access) ----

class ToggleFlashlightTool : LyraTool {
    override val name = "toggle_flashlight"
    override val description = "Turn the device camera flashlight/torch ON or OFF."
    override val category = ToolCategory.DEVICE_CONTROLS
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("state", "on or off", required = true)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val raw = args["state"].orEmpty().trim().lowercase(Locale.ROOT)
        val enable = when (raw) {
            "on", "true", "enable", "1", "chalu" -> true
            "off", "false", "disable", "0", "band" -> false
            else -> return ToolResult(false, "State 'on' ya 'off' honi chahiye.")
        }
        return runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ToolResult(false, "Is device par flashlight available nahi hai.")
            cm.setTorchMode(cameraId, enable)
            val msg = if (enable) "Flashlight ON kar di!" else "Flashlight OFF kar di!"
            ToolResult(true, msg, msg)
        }.getOrElse {
            ToolResult(false, "Flashlight toggle fail hua: ${it.message ?: "error"}")
        }
    }
}

class SetVolumeTool : LyraTool {
    override val name = "set_volume"
    override val description = "Set device volume percentage (0-100) for media, ring, alarm, or notification."
    override val category = ToolCategory.DEVICE_CONTROLS
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("percent", "Volume level 0 to 100", required = true),
        ToolParameter("stream", "media, ring, alarm, or notification (default: media)", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val pct = args["percent"]?.toIntOrNull()?.coerceIn(0, 100)
            ?: return ToolResult(false, "Valid volume percentage (0-100) do.")
        val streamName = args["stream"].orEmpty().trim().lowercase(Locale.ROOT).ifBlank { "media" }
        val stream = when (streamName) {
            "ring", "ringer" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "notification", "notif" -> AudioManager.STREAM_NOTIFICATION
            else -> AudioManager.STREAM_MUSIC
        }
        return runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
            val target = Math.round(max * (pct / 100f)).coerceIn(0, max)
            am.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
            val msg = "${streamName.replaceFirstChar { it.uppercase() }} volume $pct% set ho gaya."
            ToolResult(true, msg, msg)
        }.getOrElse {
            ToolResult(false, "Volume change nahi ho paya: ${it.message ?: "permission/DND"}")
        }
    }
}

class OpenSystemPanelTool : LyraTool {
    override val name = "open_system_panel"
    override val description = "Open Android system settings panel for wifi, internet, bluetooth, volume, display, sound, or nfc."
    override val category = ToolCategory.DEVICE_CONTROLS
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("panel", "wifi, internet, bluetooth, volume, display, sound, or nfc", required = true)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val panel = args["panel"].orEmpty().trim().lowercase(Locale.ROOT)
        val intent = when (panel) {
            "wifi", "internet", "data" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            } else {
                Intent(Settings.ACTION_WIFI_SETTINGS)
            }
            "volume", "sound" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_VOLUME)
            } else {
                Intent(Settings.ACTION_SOUND_SETTINGS)
            }
            "nfc" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_NFC)
            } else {
                Intent(Settings.ACTION_SETTINGS)
            }
            "bluetooth", "bt" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "display", "brightness" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            else -> Intent(Settings.ACTION_SETTINGS)
        }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

        return runCatching {
            context.startActivity(intent)
            ToolResult(true, "$panel settings panel open kar diya.")
        }.getOrElse {
            ToolResult(false, "$panel panel open nahi ho paya.")
        }
    }
}

class ClipboardReadTool : LyraTool {
    override val name = "read_clipboard"
    override val description = "Read the latest text copied on the device clipboard."
    override val category = ToolCategory.DEVICE_CONTROLS
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters: List<ToolParameter> = emptyList()

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return ToolResult(false, "Clipboard service unavailable hai.")
        val text = runCatching {
            cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        }.getOrDefault("")
        return if (text.isBlank()) ToolResult(true, "Clipboard empty hai.", "Clipboard empty hai.")
        else ToolResult(true, "Clipboard read complete (${text.length} chars).", text)
    }
}

class ClipboardWriteTool : LyraTool {
    override val name = "write_clipboard"
    override val description = "Copy text directly to the device clipboard."
    override val category = ToolCategory.DEVICE_CONTROLS
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("text", "Text to copy to clipboard", required = true)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val text = args["text"].orEmpty()
        if (text.isBlank()) return ToolResult(false, "Copy karne ke liye text empty hai.")
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("LYRA", text))
            ToolResult(true, "Clipboard par copy ho gaya!", text)
        }.getOrElse {
            ToolResult(false, "Clipboard copy fail hua.")
        }
    }
}

class OpenMapsNavigationTool : LyraTool {
    override val name = "open_maps"
    override val description = "Open Google Maps search or directions for a place, landmark, or address."
    override val category = ToolCategory.DEVICE_CONTROLS
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("destination", "Place or address to search or navigate to", required = true),
        ToolParameter("mode", "search or directions (default: directions)", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val dest = args["destination"].orEmpty().trim()
        if (dest.isBlank()) return ToolResult(false, "Destination empty hai.")
        val mode = args["mode"].orEmpty().trim().lowercase(Locale.ROOT)
        val encoded = URLEncoder.encode(dest, "UTF-8")
        val uri = if (mode == "search") {
            Uri.parse("geo:0,0?q=$encoded")
        } else {
            Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$encoded")
        }
        return runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            ToolResult(true, "Maps me '$dest' open kar diya!")
        }.getOrElse {
            ToolResult(false, "Maps open nahi ho paya.")
        }
    }
}

// ---- PRODUCTIVITY (Calendar, Todos, Expenses, Habits, Weather, Routine Macros) ----

class AddCalendarEventTool : LyraTool {
    override val name = "add_calendar_event"
    override val description = "Open Android Calendar pre-filled with a new event (zero dangerous calendar permission needed)."
    override val category = ToolCategory.PRODUCTIVITY
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("title", "Event title", required = true),
        ToolParameter("date", "Optional date in YYYY-MM-DD (defaults to today)", required = false),
        ToolParameter("time", "Optional start time in HH:mm (24h, defaults to next hour)", required = false),
        ToolParameter("description", "Optional event notes", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val title = args["title"].orEmpty().trim()
        if (title.isBlank()) return ToolResult(false, "Event title empty hai.")
        val cal = Calendar.getInstance()
        val dateStr = args["date"].orEmpty().trim()
        if (dateStr.isNotBlank()) {
            runCatching {
                val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateStr)
                if (parsed != null) {
                    val tmp = Calendar.getInstance().apply { time = parsed }
                    cal.set(tmp.get(Calendar.YEAR), tmp.get(Calendar.MONTH), tmp.get(Calendar.DAY_OF_MONTH))
                }
            }
        }
        val timeStr = args["time"].orEmpty().trim()
        val hm = Regex("""(\d{1,2}):(\d{2})""").find(timeStr)
        if (hm != null) {
            cal.set(Calendar.HOUR_OF_DAY, hm.groupValues[1].toInt().coerceIn(0, 23))
            cal.set(Calendar.MINUTE, hm.groupValues[2].toInt().coerceIn(0, 59))
        } else {
            cal.add(Calendar.HOUR_OF_DAY, 1)
            cal.set(Calendar.MINUTE, 0)
        }
        val beginMs = cal.timeInMillis
        val endMs = beginMs + 60 * 60 * 1000L

        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            val desc = args["description"].orEmpty().trim()
            if (desc.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, desc)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolResult(true, "Calendar event '$title' ready hai — Save tap kar do.")
        }.getOrElse {
            ToolResult(false, "Calendar app open nahi ho paya.")
        }
    }
}

class AddTodoTool(private val store: PersonalProductivityStore) : LyraTool {
    override val name = "todo_add"
    override val description = "Save a new task/todo item locally."
    override val category = ToolCategory.PRODUCTIVITY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("title", "Task title", required = true),
        ToolParameter("due", "Optional due date/time hint", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val title = args["title"].orEmpty().trim()
        if (title.isBlank()) return ToolResult(false, "Todo title empty hai.")
        val item = store.addTodo(title, args["due"].orEmpty())
        val suffix = if (item.dueHint.isNotBlank()) " (${item.dueHint})" else ""
        return ToolResult(true, "Todo saved: ${item.title}$suffix")
    }
}

class ListTodosTool(private val store: PersonalProductivityStore) : LyraTool {
    override val name = "todo_list"
    override val description = "List saved pending or all todos."
    override val category = ToolCategory.PRODUCTIVITY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("include_done", "true or false (default: false)", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val includeDone = args["include_done"].equals("true", ignoreCase = true)
        val items = store.listTodos(includeDone)
        if (items.isEmpty()) return ToolResult(true, "Abhi koi pending todo nahi hai!")
        val lines = items.joinToString("\n") { item ->
            val mark = if (item.done) "✓" else "○"
            val due = if (item.dueHint.isNotBlank()) " · ${item.dueHint}" else ""
            "$mark ${item.title}$due"
        }
        return ToolResult(true, "${items.size} todo(s) mile.", lines)
    }
}

class CompleteTodoTool(private val store: PersonalProductivityStore) : LyraTool {
    override val name = "todo_complete"
    override val description = "Mark a saved todo item as completed by title keyword or ID."
    override val category = ToolCategory.PRODUCTIVITY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("query", "Todo title keyword or ID", required = true)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val matched = store.completeTodo(args["query"].orEmpty())
            ?: return ToolResult(false, "Matching pending todo nahi mila.")
        return ToolResult(true, "Completed: ${matched.title}")
    }
}

class LogExpenseTool(private val store: PersonalProductivityStore) : LyraTool {
    override val name = "expense_log"
    override val description = "Log a daily expense (amount, category, optional note) locally."
    override val category = ToolCategory.PRODUCTIVITY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("amount", "Numeric amount spent (e.g. 250)", required = true),
        ToolParameter("category", "Category e.g. Food, Travel, Shopping, Bills", required = false),
        ToolParameter("note", "Optional short description", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val amount = args["amount"]?.replace(",", "")?.replace("₹", "")?.trim()?.toDoubleOrNull()
            ?: return ToolResult(false, "Valid amount number do.")
        val entry = store.logExpense(amount, args["category"].orEmpty(), args["note"].orEmpty())
        val note = if (entry.note.isNotBlank()) " (${entry.note})" else ""
        return ToolResult(true, "Expense logged: ₹${"%.0f".format(entry.amount)} · ${entry.category}$note")
    }
}

class ExpenseSummaryTool(private val store: PersonalProductivityStore) : LyraTool {
    override val name = "expense_summary"
    override val description = "Get today's and this month's expense totals broken down by category."
    override val category = ToolCategory.PRODUCTIVITY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters: List<ToolParameter> = emptyList()

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val summary = store.getExpenseSummary()
        val lines = mutableListOf<String>()
        lines.add("Aaj ka kharch: ₹${"%.0f".format(summary.todayTotal)}")
        lines.add("Is mahine ka total: ₹${"%.0f".format(summary.monthTotal)}")
        if (summary.byCategory.isNotEmpty()) {
            lines.add("Categories:")
            summary.byCategory.forEach { (cat, total) ->
                lines.add("- $cat: ₹${"%.0f".format(total)}")
            }
        }
        return ToolResult(true, "Expense summary ready hai.", lines.joinToString("\n"))
    }
}

class HabitCheckInTool(private val store: PersonalProductivityStore) : LyraTool {
    override val name = "habit_checkin"
    override val description = "Log a daily habit or fitness check-in (water, workout, study, steps, sleep, etc.) and update streak."
    override val category = ToolCategory.PRODUCTIVITY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("habit", "Habit name e.g. Water, Workout, Study", required = true)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val name = args["habit"].orEmpty().trim()
        if (name.isBlank()) return ToolResult(false, "Habit ka naam empty hai.")
        val entry = store.checkInHabit(name)
        val msg = "${entry.name} checked in! Streak: ${entry.streak} din (Total: ${entry.totalCount})"
        return ToolResult(true, msg, msg)
    }
}

class HabitSummaryTool(private val store: PersonalProductivityStore) : LyraTool {
    override val name = "habit_summary"
    override val description = "Show all tracked habits with their current daily streaks."
    override val category = ToolCategory.PRODUCTIVITY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters: List<ToolParameter> = emptyList()

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val list = store.listHabits()
        if (list.isEmpty()) return ToolResult(true, "Abhi koi habit track nahi hui hai.")
        val out = list.joinToString("\n") { "- ${it.name}: ${it.streak} din streak (last: ${it.lastCheckInDay})" }
        return ToolResult(true, "${list.size} habits tracked.", out)
    }
}

class WeatherTool : LyraTool {
    override val name = "get_weather"
    override val description = "Get live current weather and today's high/low forecast for any city using Open-Meteo (no API key needed)."
    override val category = ToolCategory.PRODUCTIVITY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("city", "City name e.g. Delhi, Mumbai, Jaipur", required = true)
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult =
        withContext(Dispatchers.IO) {
            val city = args["city"].orEmpty().trim()
            if (city.isBlank()) return@withContext ToolResult(false, "City ka naam empty hai.")
            runCatching {
                val enc = URLEncoder.encode(city, "UTF-8")
                val geoReq = Request.Builder()
                    .url("https://geocoding-api.open-meteo.com/v1/search?name=$enc&count=1&format=json")
                    .build()
                val geoBody = client.newCall(geoReq).execute().use { it.body?.string().orEmpty() }
                val results = JSONObject(geoBody).optJSONArray("results")
                if (results == null || results.length() == 0) {
                    return@withContext ToolResult(false, "'$city' location nahi mili.")
                }
                val place = results.getJSONObject(0)
                val lat = place.getDouble("latitude")
                val lon = place.getDouble("longitude")
                val displayName = buildString {
                    append(place.optString("name", city))
                    val admin = place.optString("admin1", "")
                    if (admin.isNotBlank()) append(", $admin")
                }

                val fxReq = Request.Builder()
                    .url("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1")
                    .build()
                val fxBody = client.newCall(fxReq).execute().use { it.body?.string().orEmpty() }
                val fxJson = JSONObject(fxBody)
                val cur = fxJson.getJSONObject("current")
                val temp = cur.optDouble("temperature_2m", 0.0)
                val hum = cur.optInt("relative_humidity_2m", 0)
                val wind = cur.optDouble("wind_speed_10m", 0.0)
                val code = cur.optInt("weather_code", -1)
                val daily = fxJson.optJSONObject("daily")
                val hi = daily?.optJSONArray("temperature_2m_max")?.optDouble(0, temp) ?: temp
                val lo = daily?.optJSONArray("temperature_2m_min")?.optDouble(0, temp) ?: temp
                val cond = weatherCodeText(code)

                val out = "$displayName — $cond\n" +
                    "Temp: ${"%.1f".format(temp)}°C (High ${"%.1f".format(hi)}°C / Low ${"%.1f".format(lo)}°C)\n" +
                    "Humidity: $hum% · Wind: ${"%.1f".format(wind)} km/h"
                ToolResult(true, "$displayName: ${"%.1f".format(temp)}°C, $cond", out)
            }.getOrElse {
                ToolResult(false, "Weather fetch fail hua: ${it.message ?: "network error"}")
            }
        }

    private fun weatherCodeText(code: Int): String = when (code) {
        0 -> "Clear sky"
        1, 2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Foggy"
        51, 53, 55 -> "Light drizzle"
        61, 63, 65 -> "Rain"
        71, 73, 75 -> "Snowfall"
        80, 81, 82 -> "Rain showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Moderate weather"
    }
}

class RunRoutineMacroTool(private val store: PersonalProductivityStore) : LyraTool {
    override val name = "run_routine_macro"
    override val description = "Run a multi-step daily routine macro: good_night, focus_mode, study_mode, or morning_briefing."
    override val category = ToolCategory.PRODUCTIVITY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("routine", "good_night, focus_mode, study_mode, or morning_briefing", required = true)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val routine = args["routine"].orEmpty().trim().lowercase(Locale.ROOT).replace(" ", "_")
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val notes = mutableListOf<String>()

        when (routine) {
            "good_night", "night" -> {
                setTorchQuiet(context, false)?.let(notes::add)
                am?.let {
                    runCatching { it.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) }
                    notes.add("Media volume muted")
                }
                notes.add("Sleep mode ready — Shubh Ratri!")
            }
            "focus_mode", "focus", "study_mode", "study" -> {
                am?.let {
                    runCatching {
                        val max = it.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        it.setStreamVolume(AudioManager.STREAM_MUSIC, (max * 0.25f).toInt(), 0)
                    }
                    notes.add("Media volume set to 25%")
                }
                val pending = store.listTodos(false).take(3)
                if (pending.isNotEmpty()) {
                    notes.add("Top focus tasks: " + pending.joinToString(", ") { it.title })
                } else {
                    notes.add("No pending todos — deep focus session started!")
                }
            }
            "morning_briefing", "morning" -> {
                val todos = store.listTodos(false)
                val habits = store.listHabits()
                val exp = store.getExpenseSummary()
                notes.add("Pending todos: ${todos.size}")
                if (todos.isNotEmpty()) notes.add("Next: ${todos.take(3).joinToString(", ") { it.title }}")
                notes.add("This month expense: ₹${"%.0f".format(exp.monthTotal)}")
                if (habits.isNotEmpty()) {
                    notes.add("Active habits: " + habits.take(3).joinToString(", ") { "${it.name} (${it.streak}d)" })
                }
            }
            else -> return ToolResult(false, "Unknown routine '$routine'. Use: good_night, focus_mode, study_mode, morning_briefing.")
        }

        val out = notes.joinToString("\n") { "• $it" }
        return ToolResult(true, "$routine routine complete!", out)
    }

    private fun setTorchQuiet(context: Context, on: Boolean): String? = runCatching {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return null
        cm.setTorchMode(id, on)
        if (on) "Flashlight ON" else "Flashlight OFF"
    }.getOrNull()
}
