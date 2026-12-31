package com.lyra.ai.core.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class TodoItem(
    val id: Long,
    val title: String,
    val dueHint: String = "",
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class ExpenseEntry(
    val id: Long,
    val amount: Double,
    val category: String,
    val note: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class ExpenseSummary(
    val todayTotal: Double,
    val monthTotal: Double,
    val byCategory: Map<String, Double>,
    val count: Int
)

data class HabitEntry(
    val name: String,
    val lastCheckInDay: String,
    val streak: Int,
    val totalCount: Int
)

/**
 * Thread-safe, atomic JSON-backed local store for Todos, Expense tracking,
 * and Habit/Fitness streaks used by LYRA's Productivity skills.
 */
class PersonalProductivityStore(private val storageFile: File) {

    private val lock = Any()
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val monthFormat = SimpleDateFormat("yyyy-MM", Locale.US)

    private fun readRoot(): JSONObject {
        if (!storageFile.exists()) return JSONObject()
        return runCatching {
            JSONObject(storageFile.readText(Charsets.UTF_8))
        }.getOrElse { JSONObject() }
    }

    private fun writeRoot(root: JSONObject) {
        storageFile.parentFile?.mkdirs()
        val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
        tmp.writeText(root.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(storageFile)) {
            storageFile.writeText(root.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    // ---- TODOS ----

    fun addTodo(title: String, dueHint: String = ""): TodoItem = synchronized(lock) {
        val cleanTitle = title.trim()
        val root = readRoot()
        val arr = root.optJSONArray("todos") ?: JSONArray()
        val id = System.currentTimeMillis()
        val item = TodoItem(
            id = id,
            title = cleanTitle,
            dueHint = dueHint.trim(),
            done = false,
            createdAt = id
        )
        arr.put(JSONObject().apply {
            put("id", item.id)
            put("title", item.title)
            put("dueHint", item.dueHint)
            put("done", false)
            put("createdAt", item.createdAt)
        })
        root.put("todos", arr)
        writeRoot(root)
        item
    }

    fun listTodos(includeDone: Boolean = false): List<TodoItem> = synchronized(lock) {
        val root = readRoot()
        val arr = root.optJSONArray("todos") ?: return@synchronized emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val done = obj.optBoolean("done", false)
                if (!includeDone && done) continue
                add(
                    TodoItem(
                        id = obj.optLong("id", 0L),
                        title = obj.optString("title", ""),
                        dueHint = obj.optString("dueHint", ""),
                        done = done,
                        createdAt = obj.optLong("createdAt", 0L)
                    )
                )
            }
        }
    }

    fun completeTodo(query: String): TodoItem? = synchronized(lock) {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return@synchronized null
        val root = readRoot()
        val arr = root.optJSONArray("todos") ?: return@synchronized null
        var matched: TodoItem? = null
        val idMatch = q.toLongOrNull()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optBoolean("done", false)) continue
            val id = obj.optLong("id", 0L)
            val title = obj.optString("title", "")
            val hit = (idMatch != null && id == idMatch) || title.lowercase(Locale.ROOT).contains(q)
            if (hit) {
                obj.put("done", true)
                matched = TodoItem(
                    id = id,
                    title = title,
                    dueHint = obj.optString("dueHint", ""),
                    done = true,
                    createdAt = obj.optLong("createdAt", 0L)
                )
                break
            }
        }
        if (matched != null) {
            root.put("todos", arr)
            writeRoot(root)
        }
        matched
    }

    // ---- EXPENSES ----

    fun logExpense(amount: Double, category: String, note: String = ""): ExpenseEntry = synchronized(lock) {
        val cleanCat = category.trim().ifBlank { "General" }.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
        }
        val root = readRoot()
        val arr = root.optJSONArray("expenses") ?: JSONArray()
        val now = System.currentTimeMillis()
        val entry = ExpenseEntry(
            id = now,
            amount = amount.coerceAtLeast(0.0),
            category = cleanCat,
            note = note.trim(),
            timestamp = now
        )
        arr.put(JSONObject().apply {
            put("id", entry.id)
            put("amount", entry.amount)
            put("category", entry.category)
            put("note", entry.note)
            put("timestamp", entry.timestamp)
        })
        root.put("expenses", arr)
        writeRoot(root)
        entry
    }

    fun getExpenseSummary(): ExpenseSummary = synchronized(lock) {
        val root = readRoot()
        val arr = root.optJSONArray("expenses") ?: return@synchronized ExpenseSummary(0.0, 0.0, emptyMap(), 0)
        val todayKey = dayFormat.format(Date())
        val monthKey = monthFormat.format(Date())
        var todayTotal = 0.0
        var monthTotal = 0.0
        val byCat = linkedMapOf<String, Double>()
        var count = 0
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val ts = obj.optLong("timestamp", 0L)
            val amt = obj.optDouble("amount", 0.0)
            val cat = obj.optString("category", "General").ifBlank { "General" }
            val date = Date(ts)
            if (dayFormat.format(date) == todayKey) todayTotal += amt
            if (monthFormat.format(date) == monthKey) {
                monthTotal += amt
                byCat[cat] = (byCat[cat] ?: 0.0) + amt
                count++
            }
        }
        val sortedCats = byCat.entries.sortedByDescending { it.value }.associate { it.key to it.value }
        ExpenseSummary(todayTotal, monthTotal, sortedCats, count)
    }

    // ---- HABITS ----

    fun checkInHabit(name: String): HabitEntry = synchronized(lock) {
        val cleanName = name.trim().replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
        }
        val key = cleanName.lowercase(Locale.ROOT)
        val today = dayFormat.format(Date())
        val yesterday = dayFormat.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.time)

        val root = readRoot()
        val habitsObj = root.optJSONObject("habits") ?: JSONObject()
        val existing = habitsObj.optJSONObject(key)
        val updated = if (existing == null) {
            HabitEntry(cleanName, today, streak = 1, totalCount = 1)
        } else {
            val lastDay = existing.optString("lastCheckInDay", "")
            val oldStreak = existing.optInt("streak", 0)
            val oldTotal = existing.optInt("totalCount", 0)
            val newStreak = when (lastDay) {
                today -> oldStreak.coerceAtLeast(1)
                yesterday -> oldStreak + 1
                else -> 1
            }
            val newTotal = if (lastDay == today) oldTotal.coerceAtLeast(1) else oldTotal + 1
            HabitEntry(
                name = existing.optString("name", cleanName),
                lastCheckInDay = today,
                streak = newStreak,
                totalCount = newTotal
            )
        }
        habitsObj.put(key, JSONObject().apply {
            put("name", updated.name)
            put("lastCheckInDay", updated.lastCheckInDay)
            put("streak", updated.streak)
            put("totalCount", updated.totalCount)
        })
        root.put("habits", habitsObj)
        writeRoot(root)
        updated
    }

    fun listHabits(): List<HabitEntry> = synchronized(lock) {
        val root = readRoot()
        val habitsObj = root.optJSONObject("habits") ?: return@synchronized emptyList()
        val keys = habitsObj.keys()
        buildList {
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = habitsObj.optJSONObject(k) ?: continue
                add(
                    HabitEntry(
                        name = obj.optString("name", k),
                        lastCheckInDay = obj.optString("lastCheckInDay", ""),
                        streak = obj.optInt("streak", 0),
                        totalCount = obj.optInt("totalCount", 0)
                    )
                )
            }
        }.sortedByDescending { it.streak }
    }
}
