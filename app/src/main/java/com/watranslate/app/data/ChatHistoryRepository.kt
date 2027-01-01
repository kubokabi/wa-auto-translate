package com.watranslate.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * 100% local persistent AI chatbot history stored in internal app storage (filesDir).
 * Shared live via StateFlow between the Floating Overlay Mini Chat and the Main App AI Chat tab.
 */
class ChatHistoryRepository(private val context: Context) {

    private val storageFile: File
        get() = File(context.filesDir, "atrans_chat_history.json")

    private val mutex = Mutex()
    private val _messages = MutableStateFlow<List<ChatMessage>>(loadFromDisk())
    val messagesFlow: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    suspend fun addMessage(isUser: Boolean, text: String): ChatMessage = mutex.withLock {
        val msg = ChatMessage(isUser = isUser, text = text.trim())
        val updated = (_messages.value + msg).takeLast(100)
        _messages.value = updated
        persistToDisk(updated)
        msg
    }

    suspend fun clearHistory() = mutex.withLock {
        _messages.value = emptyList()
        withContext(Dispatchers.IO) {
            if (storageFile.exists()) storageFile.delete()
        }
    }

    private fun loadFromDisk(): List<ChatMessage> {
        return try {
            if (!storageFile.exists()) return emptyList()
            val arr = JSONArray(storageFile.readText())
            val list = mutableListOf<ChatMessage>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    ChatMessage(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        isUser = obj.optBoolean("isUser", false),
                        text = obj.optString("text", ""),
                        timestamp = obj.optLong("timestamp", 0L)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun persistToDisk(list: List<ChatMessage>) = withContext(Dispatchers.IO) {
        try {
            val arr = JSONArray()
            list.forEach { m ->
                arr.put(
                    JSONObject().apply {
                        put("id", m.id)
                        put("isUser", m.isUser)
                        put("text", m.text)
                        put("timestamp", m.timestamp)
                    }
                )
            }
            storageFile.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }
}
