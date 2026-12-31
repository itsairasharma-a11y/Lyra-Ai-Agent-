package com.lyra.ai.core.data

import com.lyra.ai.core.data.db.ChatMessageEntity
import com.lyra.ai.core.data.db.ChatSessionEntity
import com.lyra.ai.core.data.db.LyraDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class ChatRepository(
    private val dao: LyraDao,
    private val memoryStore: MemoryStore,
    private val routineStore: RoutineStore? = null,
    private val journalStore: JournalStore? = null
) {
    val sessionsFlow: Flow<List<ChatSessionEntity>> = dao.observeSessions()

    private val _activeSessionId = MutableStateFlow(-1L)
    val activeSessionId: StateFlow<Long> = _activeSessionId.asStateFlow()

    fun setActiveSession(sessionId: Long) {
        if (sessionId > 0L) _activeSessionId.value = sessionId
    }

    fun observeMessages(sessionId: Long): Flow<List<ChatMessageEntity>> =
        dao.observeMessages(sessionId)

    suspend fun getOrCreateActiveSession(): Long = withContext(Dispatchers.IO) {
        val current = _activeSessionId.value
        val id = if (current > 0L) current
        else dao.getLatestSession()?.id ?: dao.insertSession(ChatSessionEntity(title = "Nayi baat"))
        _activeSessionId.value = id
        id
    }

    suspend fun createNewSession(title: String = "Nayi baat"): Long = withContext(Dispatchers.IO) {
        val id = dao.insertSession(ChatSessionEntity(title = title))
        _activeSessionId.value = id
        id
    }

    suspend fun getAllSessionsCount(): Int = withContext(Dispatchers.IO) {
        dao.getAllSessions().size
    }

    suspend fun getMessages(sessionId: Long): List<ChatMessageEntity> =
        withContext(Dispatchers.IO) { dao.getMessagesForSession(sessionId) }

    /**
     * Compact recent transcript shared with Gemini Live so switching Text -> Voice
     * preserves immediate conversation context with zero re-explaining.
     */
    suspend fun buildRecentTranscriptContext(sessionId: Long, limit: Int = 8): String =
        withContext(Dispatchers.IO) {
            val msgs = dao.getMessagesForSession(sessionId)
                .filter { !it.isError && it.content.isNotBlank() }
                .takeLast(limit)
            if (msgs.isEmpty()) return@withContext ""
            msgs.joinToString("\n") { m ->
                val speaker = if (m.role == "user") "User" else "LYRA"
                "$speaker: ${m.content.replace("\n", " ").take(200)}"
            }
        }

    /**
     * Appends a finalized Gemini Live voice turn to the shared session while preventing
     * duplicate messages on reconnects or repeated turnComplete callbacks.
     */
    suspend fun addVoiceTurnIfNew(
        sessionId: Long,
        role: String,
        transcript: String,
        modelUsed: String? = null
    ): Boolean =
        withContext(Dispatchers.IO) {
            val clean = transcript.trim()
            if (sessionId <= 0L || clean.isEmpty()) return@withContext false
            val lastSameRole = dao.getMessagesForSession(sessionId)
                .lastOrNull { it.role == role }
            if (lastSameRole != null && lastSameRole.content.removePrefix("[Voice] ").trim().equals(clean, ignoreCase = true)) {
                return@withContext false
            }
            addMessage(
                sessionId = sessionId,
                role = role,
                content = "[Voice] $clean",
                modelUsed = if (role == "model") modelUsed else null
            )
            true
        }

    suspend fun addMessage(
        sessionId: Long,
        role: String,
        content: String,
        attachmentName: String? = null,
        attachmentMime: String? = null,
        attachmentUri: String? = null,
        modelUsed: String? = null,
        isError: Boolean = false
    ): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val id = dao.insertMessage(
            ChatMessageEntity(
                sessionId = sessionId,
                role = role,
                content = content,
                attachmentName = attachmentName,
                attachmentMime = attachmentMime,
                attachmentUri = attachmentUri,
                modelUsed = modelUsed?.takeIf { it.isNotBlank() },
                isError = isError,
                timestamp = now
            )
        )
        dao.touchSession(sessionId, now)
        id
    }

    suspend fun updateSessionTitleIfFirst(sessionId: Long, firstUserText: String) =
        withContext(Dispatchers.IO) {
            val snippet = firstUserText.trim().replace("\n", " ").take(38)
            if (snippet.isNotEmpty()) {
                dao.updateSessionMeta(sessionId, snippet, System.currentTimeMillis())
            }
        }

    suspend fun updateMessage(messageId: Long, content: String, isError: Boolean = false) =
        withContext(Dispatchers.IO) {
            dao.updateMessageContent(messageId, content, isError)
        }

    suspend fun renameSession(sessionId: Long, newTitle: String) = withContext(Dispatchers.IO) {
        val clean = newTitle.trim().replace("\n", " ").take(48)
        if (clean.isNotEmpty()) {
            dao.updateSessionMeta(sessionId, clean, System.currentTimeMillis())
        }
    }

    /**
     * Creates a new branched session copying messages from [sourceSessionId] up to and including
     * [upToMessageId] (or all messages when [upToMessageId] is null). Switches active session to it.
     */
    suspend fun branchFromMessage(
        sourceSessionId: Long,
        upToMessageId: Long? = null
    ): Long = withContext(Dispatchers.IO) {
        val sourceSession = dao.getAllSessions().firstOrNull { it.id == sourceSessionId }
        val allMsgs = dao.getMessagesForSession(sourceSessionId)
        val branchMsgs = if (upToMessageId != null && upToMessageId > 0L) {
            val cutIdx = allMsgs.indexOfFirst { it.id == upToMessageId }
            if (cutIdx >= 0) allMsgs.subList(0, cutIdx + 1) else allMsgs
        } else {
            allMsgs
        }
        val actualCutId = branchMsgs.lastOrNull()?.id
        val now = System.currentTimeMillis()
        val newTitle = buildBranchTitle(sourceSession?.title ?: "Chat")
        val newSessionId = dao.insertSession(
            ChatSessionEntity(
                title = newTitle,
                parentSessionId = sourceSessionId,
                branchFromMessageId = actualCutId,
                createdAt = now,
                updatedAt = now
            )
        )
        for (msg in branchMsgs) {
            dao.insertMessage(
                ChatMessageEntity(
                    sessionId = newSessionId,
                    role = msg.role,
                    content = msg.content,
                    attachmentName = msg.attachmentName,
                    attachmentMime = msg.attachmentMime,
                    attachmentUri = msg.attachmentUri,
                    modelUsed = msg.modelUsed,
                    isError = msg.isError,
                    timestamp = msg.timestamp
                )
            )
        }
        _activeSessionId.value = newSessionId
        newSessionId
    }

    suspend fun clearSession(sessionId: Long) = withContext(Dispatchers.IO) {
        dao.clearMessagesInSession(sessionId)
        dao.updateSessionMeta(sessionId, "Nayi baat", System.currentTimeMillis())
    }

    suspend fun deleteSession(sessionId: Long) = withContext(Dispatchers.IO) {
        dao.deleteSession(sessionId)
    }

    companion object {
        internal fun buildBranchTitle(parentTitle: String): String {
            val base = parentTitle
                .trim()
                .replace(Regex("""\s*·\s*Branch(\s*\d+)?$""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifEmpty { "Chat" }
                .take(28)
            return "$base · Branch"
        }
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        root.put("format", "lyra_ai_backup")
        root.put("version", 2)
        root.put("exportedAt", System.currentTimeMillis())

        val sessionsArr = JSONArray()
        val sessions = dao.getAllSessions()
        val allMessages = dao.getAllMessages().groupBy { it.sessionId }
        for (session in sessions) {
            val sObj = JSONObject().apply {
                put("title", session.title)
                put("createdAt", session.createdAt)
                put("updatedAt", session.updatedAt)
            }
            val mArr = JSONArray()
            for (msg in allMessages[session.id].orEmpty()) {
                mArr.put(
                    JSONObject().apply {
                        put("role", msg.role)
                        put("content", msg.content)
                        put("attachmentName", msg.attachmentName ?: JSONObject.NULL)
                        put("attachmentMime", msg.attachmentMime ?: JSONObject.NULL)
                        put("modelUsed", msg.modelUsed ?: JSONObject.NULL)
                        put("isError", msg.isError)
                        put("timestamp", msg.timestamp)
                    }
                )
            }
            sObj.put("messages", mArr)
            sessionsArr.put(sObj)
        }
        root.put("sessions", sessionsArr)

        val memArr = JSONArray()
        for (mem in memoryStore.getAllDecrypted()) {
            memArr.put(
                JSONObject().apply {
                    put("category", mem.category.name)
                    put("content", mem.content)
                    put("createdAt", mem.createdAt)
                    put("updatedAt", mem.updatedAt)
                }
            )
        }
        root.put("memories", memArr)

        val routinesArr = JSONArray()
        routineStore?.getAllDecrypted()?.forEach { routine ->
            routinesArr.put(
                JSONObject().apply {
                    put("title", routine.title)
                    put("steps", JSONArray().apply { routine.steps.forEach { put(it) } })
                    put("createdAt", routine.createdAt)
                    put("lastRunAt", routine.lastRunAt)
                }
            )
        }
        root.put("routines", routinesArr)

        val journalArr = JSONArray()
        journalStore?.getAllDecrypted()?.forEach { entry ->
            journalArr.put(
                JSONObject().apply {
                    put("dateKey", entry.dateKey)
                    put("content", entry.content)
                    put("source", entry.source)
                    put("timestamp", entry.timestamp)
                }
            )
        }
        root.put("journal", journalArr)

        root.toString(2)
    }

    suspend fun importBackupJson(jsonText: String): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val root = JSONObject(jsonText)
        val sessionsArr = root.optJSONArray("sessions") ?: JSONArray()
        var importedMessages = 0

        if (sessionsArr.length() > 0) {
            dao.deleteAllSessions()
            for (i in 0 until sessionsArr.length()) {
                val sObj = sessionsArr.getJSONObject(i)
                val newSessionId = dao.insertSession(
                    ChatSessionEntity(
                        title = sObj.optString("title", "Imported chat"),
                        createdAt = sObj.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = sObj.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
                val mArr = sObj.optJSONArray("messages") ?: JSONArray()
                for (j in 0 until mArr.length()) {
                    val mObj = mArr.getJSONObject(j)
                    dao.insertMessage(
                        ChatMessageEntity(
                            sessionId = newSessionId,
                            role = mObj.optString("role", "user"),
                            content = mObj.optString("content", ""),
                            attachmentName = mObj.optString("attachmentName").takeIf { it.isNotBlank() && it != "null" },
                            attachmentMime = mObj.optString("attachmentMime").takeIf { it.isNotBlank() && it != "null" },
                            modelUsed = mObj.optString("modelUsed").takeIf { it.isNotBlank() && it != "null" },
                            isError = mObj.optBoolean("isError", false),
                            timestamp = mObj.optLong("timestamp", System.currentTimeMillis())
                        )
                    )
                    importedMessages++
                }
            }
        }

        val memArr = root.optJSONArray("memories") ?: JSONArray()
        val importedMemories = mutableListOf<MemoryItem>()
        for (i in 0 until memArr.length()) {
            val mObj = memArr.getJSONObject(i)
            val content = mObj.optString("content", "").trim()
            if (content.isNotEmpty()) {
                val catName = mObj.optString("category", MemoryCategory.FACT.name)
                importedMemories.add(
                    MemoryItem(
                        id = 0,
                        category = MemoryCategory.entries.firstOrNull { it.name == catName } ?: MemoryCategory.FACT,
                        content = content,
                        createdAt = mObj.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = mObj.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
        }
        if (importedMemories.isNotEmpty()) {
            memoryStore.replaceAllFromBackup(importedMemories)
        }

        val routinesArr = root.optJSONArray("routines") ?: JSONArray()
        if (routineStore != null && routinesArr.length() > 0) {
            val list = mutableListOf<SavedRoutineItem>()
            for (i in 0 until routinesArr.length()) {
                val rObj = routinesArr.getJSONObject(i)
                val title = rObj.optString("title", "").trim()
                val stepsArr = rObj.optJSONArray("steps") ?: JSONArray()
                val steps = buildList {
                    for (j in 0 until stepsArr.length()) {
                        val s = stepsArr.optString(j, "").trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
                if (title.isNotEmpty() && steps.isNotEmpty()) {
                    list.add(
                        SavedRoutineItem(
                            id = 0,
                            title = title,
                            steps = steps,
                            stepCount = steps.size,
                            createdAt = rObj.optLong("createdAt", System.currentTimeMillis()),
                            lastRunAt = rObj.optLong("lastRunAt", 0L)
                        )
                    )
                }
            }
            if (list.isNotEmpty()) routineStore.replaceAllFromBackup(list)
        }

        val journalArr = root.optJSONArray("journal") ?: JSONArray()
        if (journalStore != null && journalArr.length() > 0) {
            val list = mutableListOf<JournalItem>()
            for (i in 0 until journalArr.length()) {
                val jObj = journalArr.getJSONObject(i)
                val content = jObj.optString("content", "").trim()
                if (content.isNotEmpty()) {
                    list.add(
                        JournalItem(
                            id = 0,
                            dateKey = jObj.optString("dateKey", JournalStore.todayKey()),
                            content = content,
                            source = jObj.optString("source", "TEXT"),
                            timestamp = jObj.optLong("timestamp", System.currentTimeMillis())
                        )
                    )
                }
            }
            if (list.isNotEmpty()) journalStore.replaceAllFromBackup(list)
        }

        importedMessages to importedMemories.size
    }
}
