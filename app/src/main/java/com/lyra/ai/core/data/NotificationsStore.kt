package com.lyra.ai.core.data

import com.lyra.ai.core.data.db.LyraDao
import com.lyra.ai.core.data.db.LyraNotificationEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class NotificationsStore(
    private val dao: LyraDao
) {
    val notificationsFlow: Flow<List<LyraNotificationEntity>> = dao.observeNotifications()

    suspend fun add(type: String, title: String, body: String) = withContext(Dispatchers.IO) {
        dao.insertNotification(
            LyraNotificationEntity(
                type = type,
                title = title.trim().take(120),
                body = body.trim().take(600),
                isRead = false,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun markAllRead() = withContext(Dispatchers.IO) { dao.markAllNotificationsRead() }
    suspend fun clearAll() = withContext(Dispatchers.IO) { dao.clearNotifications() }
}
