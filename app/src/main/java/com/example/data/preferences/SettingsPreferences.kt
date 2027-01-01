package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.rzxDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "rzx_settings"
)

enum class SpeedProfile(
    val id: String,
    val label: String,
    val shortLabel: String,
    val subtitle: String,
    val modelName: String,
) {
    TURBO(
        id = "TURBO",
        label = "Turbo",
        shortLabel = "Turbo",
        subtitle = "gemini-3.5-flash-lite • thinking mínimo",
        modelName = "gemini-3.5-flash-lite",
    ),
    BALANCED(
        id = "BALANCED",
        label = "Equilibrado",
        shortLabel = "Eq.",
        subtitle = "gemini-4-hydrogen • thinking baixo + failover",
        modelName = "gemini-4-hydrogen",
    ),
    DEEP(
        id = "DEEP",
        label = "Profundo",
        shortLabel = "Prof.",
        subtitle = "gemini-4-hydrogen • thinking médio + failover",
        modelName = "gemini-4-hydrogen",
    );

    companion object {
        fun fromId(id: String?): SpeedProfile = entries.firstOrNull { it.id == id } ?: TURBO
    }
}

data class RzxSettings(
    val speedProfile: SpeedProfile = SpeedProfile.TURBO,
    val maxContextMessages: Int = 8,
    val mcpCacheTtlMinutes: Int = 15,
    val defaultMcpTimeoutMs: Long = 8_000L,
    val parallelMcpSync: Boolean = true,
    val mcpEnabledInChat: Boolean = true,
    val compactSystemPrompt: Boolean = true,
    val darkTheme: Boolean = true,
)

class SettingsPreferences(private val context: Context) {
    private object Keys {
        val SPEED_PROFILE = stringPreferencesKey("speed_profile")
        val MAX_CONTEXT = intPreferencesKey("max_context_messages")
        val MCP_CACHE_TTL = intPreferencesKey("mcp_cache_ttl_minutes")
        val MCP_TIMEOUT_MS = longPreferencesKey("default_mcp_timeout_ms")
        val PARALLEL_MCP_SYNC = booleanPreferencesKey("parallel_mcp_sync")
        val MCP_ENABLED_CHAT = booleanPreferencesKey("mcp_enabled_chat")
        val COMPACT_PROMPT = booleanPreferencesKey("compact_system_prompt")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val settingsFlow: Flow<RzxSettings> = context.rzxDataStore.data.map { prefs ->
        RzxSettings(
            speedProfile = SpeedProfile.fromId(prefs[Keys.SPEED_PROFILE]),
            maxContextMessages = (prefs[Keys.MAX_CONTEXT] ?: 8).coerceIn(4, 24),
            mcpCacheTtlMinutes = (prefs[Keys.MCP_CACHE_TTL] ?: 15).coerceIn(1, 120),
            defaultMcpTimeoutMs = (prefs[Keys.MCP_TIMEOUT_MS] ?: 8_000L).coerceIn(3_000L, 30_000L),
            parallelMcpSync = prefs[Keys.PARALLEL_MCP_SYNC] ?: true,
            mcpEnabledInChat = prefs[Keys.MCP_ENABLED_CHAT] ?: true,
            compactSystemPrompt = prefs[Keys.COMPACT_PROMPT] ?: true,
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
        )
    }

    suspend fun setSpeedProfile(profile: SpeedProfile) {
        context.rzxDataStore.edit { it[Keys.SPEED_PROFILE] = profile.id }
    }

    suspend fun setMaxContextMessages(count: Int) {
        context.rzxDataStore.edit { it[Keys.MAX_CONTEXT] = count.coerceIn(4, 24) }
    }

    suspend fun setMcpCacheTtlMinutes(minutes: Int) {
        context.rzxDataStore.edit { it[Keys.MCP_CACHE_TTL] = minutes.coerceIn(1, 120) }
    }

    suspend fun setDefaultMcpTimeoutMs(timeoutMs: Long) {
        context.rzxDataStore.edit { it[Keys.MCP_TIMEOUT_MS] = timeoutMs.coerceIn(3_000L, 30_000L) }
    }

    suspend fun setParallelMcpSync(enabled: Boolean) {
        context.rzxDataStore.edit { it[Keys.PARALLEL_MCP_SYNC] = enabled }
    }

    suspend fun setMcpEnabledInChat(enabled: Boolean) {
        context.rzxDataStore.edit { it[Keys.MCP_ENABLED_CHAT] = enabled }
    }

    suspend fun setCompactSystemPrompt(enabled: Boolean) {
        context.rzxDataStore.edit { it[Keys.COMPACT_PROMPT] = enabled }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.rzxDataStore.edit { it[Keys.DARK_THEME] = dark }
    }
}
