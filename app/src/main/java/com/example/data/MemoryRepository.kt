package com.example.data

import kotlinx.coroutines.flow.Flow

class MemoryRepository(private val dao: NovexDao) {
    val allMemories: Flow<List<MemoryEntity>> = dao.observeAllMemories()
    val conversation: Flow<List<ConversationMessageEntity>> = dao.observeConversation()

    suspend fun addMemory(category: String, content: String): Long {
        val cleaned = content.trim().take(1000)
        if (cleaned.isEmpty()) return -1L
        return dao.insertMemory(MemoryEntity(category = category.ifBlank { "fact" }, content = cleaned))
    }

    suspend fun getRecentMemories(limit: Int = 25): List<MemoryEntity> =
        dao.getRecentMemories(limit)

    suspend fun deleteMemory(id: Long) = dao.deleteMemoryById(id)

    suspend fun clearAllMemories() = dao.clearAllMemories()

    suspend fun addMessage(role: String, content: String, language: String): Long {
        val cleaned = content.trim().take(8000)
        if (cleaned.isEmpty()) return -1L
        return dao.insertMessage(
            ConversationMessageEntity(
                role = role,
                content = cleaned,
                language = if (language == "ne") "ne" else "en"
            )
        )
    }

    suspend fun getRecentMessages(limit: Int = 16): List<ConversationMessageEntity> =
        dao.getRecentMessages(limit).reversed()

    suspend fun clearConversation() = dao.clearConversation()
}
