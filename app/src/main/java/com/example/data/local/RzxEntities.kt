package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "chat_sessions")
data class ChatSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ChatSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("sessionId")],
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val role: String, // "user" | "model" | "error"
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
    val ttftMs: Long? = null,
    val totalMs: Long? = null,
    val modelUsed: String? = null,
    val usedFallback: Boolean = false,
    val mcpLatencyMs: Long? = null,
    val mcpToolUsed: String? = null,
    val mcpCacheHit: Boolean = false,
)

@Entity(tableName = "mcp_servers")
data class McpServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val url: String,
    val authToken: String = "",
    val enabled: Boolean = true,
    val timeoutMs: Long = 8_000L,
    val sessionId: String? = null,
    val lastStatus: String = "IDLE", // "ONLINE" | "SLOW" | "ERROR" | "IDLE"
    val lastError: String? = null,
    val lastPingMs: Long? = null,
    val lastSyncedAt: Long? = null,
    val cachedToolsJson: String = "[]",
    val cachedToolCount: Int = 0,
)

@Entity(tableName = "latency_metrics")
data class LatencyMetricEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val source: String, // "AI" | "MCP_SYNC" | "MCP_TOOL"
    val speedProfile: String,
    val modelUsed: String,
    val ttftMs: Long,
    val totalMs: Long,
    val usedFallback: Boolean = false,
    val cacheHit: Boolean = false,
    val charsGenerated: Int = 0,
)
