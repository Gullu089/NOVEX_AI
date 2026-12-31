package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val category: String, // "preference", "identity", "instruction", "project", "fact"
    val content: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "conversation_messages")
data class ConversationMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val role: String, // "user", "assistant", "system"
    val content: String,
    val language: String, // "en", "ne"
    val timestamp: Long = System.currentTimeMillis()
)
