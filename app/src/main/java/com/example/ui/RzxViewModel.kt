package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.RzxAiEngine
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.LatencyMetricEntity
import com.example.data.local.McpServerEntity
import com.example.data.local.RzxDatabase
import com.example.data.mcp.LocalMcpTools
import com.example.data.mcp.McpBatchSyncSummary
import com.example.data.mcp.McpClient
import com.example.data.mcp.McpJsonCodec
import com.example.data.mcp.McpToolCallResult
import com.example.data.mcp.McpToolInfo
import com.example.data.preferences.RzxSettings
import com.example.data.preferences.SettingsPreferences
import com.example.data.preferences.SpeedProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "RzxViewModel"

enum class AppTab {
    CHAT,
    MCP,
    TELEMETRY,
}

sealed interface StreamingState {
    data object Idle : StreamingState
    data class Waiting(val elapsedMs: Long, val activeMcpTool: String? = null) : StreamingState
    data class Streaming(
        val text: String,
        val ttftMs: Long,
        val modelUsed: String,
        val usedFallback: Boolean,
        val mcpLatencyMs: Long? = null,
        val mcpToolUsed: String? = null,
    ) : StreamingState
}

data class ToolRunnerState(
    val tool: McpToolInfo? = null,
    val argsJson: String = "{}",
    val isRunning: Boolean = false,
    val result: McpToolCallResult? = null,
)

data class TelemetrySummary(
    val aiCount: Int = 0,
    val avgTtftMs: Long = 0L,
    val avgTotalMs: Long = 0L,
    val fallbackCount: Int = 0,
    val mcpSyncCount: Int = 0,
    val avgMcpRttMs: Long = 0L,
    val mcpCacheHitRate: Int = 0,
    val recentAiMetrics: List<LatencyMetricEntity> = emptyList(),
)

data class RzxUiState(
    val currentTab: AppTab = AppTab.CHAT,
    val settings: RzxSettings = RzxSettings(),
    val sessions: List<ChatSessionEntity> = emptyList(),
    val activeSessionId: Long? = null,
    val messages: List<ChatMessageEntity> = emptyList(),
    val streamingState: StreamingState = StreamingState.Idle,
    val mcpServers: List<McpServerEntity> = emptyList(),
    val cachedRemoteTools: List<McpToolInfo> = emptyList(),
    val isSyncingMcp: Boolean = false,
    val lastSyncSummary: McpBatchSyncSummary? = null,
    val toolRunner: ToolRunnerState = ToolRunnerState(),
    val telemetry: TelemetrySummary = TelemetrySummary(),
    val snackbarMessage: String? = null,
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RzxViewModel(application: Application) : AndroidViewModel(application) {
    private val db = RzxDatabase.getInstance(application)
    private val chatDao = db.chatDao()
    private val mcpDao = db.mcpDao()
    private val latencyDao = db.latencyDao()
    private val prefs = SettingsPreferences(application)
    private val aiEngine = RzxAiEngine()
    private val mcpClient = McpClient()

    private val _currentTab = MutableStateFlow(AppTab.CHAT)
    private val _activeSessionId = MutableStateFlow<Long?>(null)
    private val _streamingState = MutableStateFlow<StreamingState>(StreamingState.Idle)
    private val _isSyncingMcp = MutableStateFlow(false)
    private val _lastSyncSummary = MutableStateFlow<McpBatchSyncSummary?>(null)
    private val _toolRunner = MutableStateFlow(ToolRunnerState())
    private val _snackbarMessage = MutableStateFlow<String?>(null)

    private var activeGenerationJob: Job? = null
    private var waitingTickerJob: Job? = null

    val settingsFlow: StateFlow<RzxSettings> = prefs.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RzxSettings(),
    )

    private val sessionsFlow = chatDao.observeSessions()
    private val messagesFlow = _activeSessionId.flatMapLatest { sessionId ->
        if (sessionId == null) flowOf(emptyList()) else chatDao.observeMessages(sessionId)
    }
    private val mcpServersFlow = mcpDao.observeServers()
    private val recentMetricsFlow = latencyDao.observeRecentMetrics()

    private val baseDataFlow = combine(
        _currentTab,
        settingsFlow,
        sessionsFlow,
        _activeSessionId,
        messagesFlow,
    ) { tab, settings, sessions, activeId, messages ->
        RzxUiState(
            currentTab = tab,
            settings = settings,
            sessions = sessions,
            activeSessionId = activeId,
            messages = messages,
        )
    }

    private val mcpAndMetricsFlow = combine(
        _streamingState,
        mcpServersFlow,
        _isSyncingMcp,
        _lastSyncSummary,
        recentMetricsFlow,
    ) { streaming, servers, syncing, syncSummary, metrics ->
        Triple(
            Pair(streaming, servers),
            Pair(syncing, syncSummary),
            metrics,
        )
    }

    val uiState: StateFlow<RzxUiState> = combine(
        baseDataFlow,
        mcpAndMetricsFlow,
        _toolRunner,
        _snackbarMessage,
    ) { base, (streamAndServers, syncPair, metrics), runner, snackbar ->
        val (streaming, servers) = streamAndServers
        val (syncing, syncSummary) = syncPair
        val cachedRemoteTools = servers
            .filter { it.enabled }
            .flatMap { server ->
                McpJsonCodec.decodeTools(server.id, server.name, server.cachedToolsJson)
            }
        base.copy(
            streamingState = streaming,
            mcpServers = servers,
            cachedRemoteTools = cachedRemoteTools,
            isSyncingMcp = syncing,
            lastSyncSummary = syncSummary,
            toolRunner = runner,
            telemetry = buildTelemetrySummary(metrics),
            snackbarMessage = snackbar,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RzxUiState(),
    )

    init {
        viewModelScope.launch {
            val latest = chatDao.getLatestSession()
            _activeSessionId.value = latest?.id ?: chatDao.insertSession(
                ChatSessionEntity(title = "Nova conversa")
            )
        }
    }

    fun selectTab(tab: AppTab) {
        _currentTab.value = tab
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun showSnackbar(message: String) {
        _snackbarMessage.value = message
    }

    fun createNewSession() {
        stopGeneration()
        viewModelScope.launch {
            val newId = chatDao.insertSession(ChatSessionEntity(title = "Nova conversa"))
            _activeSessionId.value = newId
        }
    }

    fun selectSession(sessionId: Long) {
        stopGeneration()
        _activeSessionId.value = sessionId
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            chatDao.deleteSession(sessionId)
            if (_activeSessionId.value == sessionId) {
                val next = chatDao.getLatestSession()
                _activeSessionId.value = next?.id ?: chatDao.insertSession(
                    ChatSessionEntity(title = "Nova conversa")
                )
            }
        }
    }

    fun clearCurrentChat() {
        stopGeneration()
        val sessionId = _activeSessionId.value ?: return
        viewModelScope.launch {
            chatDao.clearMessages(sessionId)
            chatDao.updateSessionTitle(sessionId, "Nova conversa")
            showSnackbar("Conversa limpa.")
        }
    }

    fun setSpeedProfile(profile: SpeedProfile) {
        viewModelScope.launch {
            prefs.setSpeedProfile(profile)
        }
    }

    fun setMaxContextMessages(count: Int) {
        viewModelScope.launch { prefs.setMaxContextMessages(count) }
    }

    fun setMcpCacheTtlMinutes(minutes: Int) {
        viewModelScope.launch { prefs.setMcpCacheTtlMinutes(minutes) }
    }

    fun setDefaultMcpTimeoutMs(timeoutMs: Long) {
        viewModelScope.launch { prefs.setDefaultMcpTimeoutMs(timeoutMs) }
    }

    fun setParallelMcpSync(enabled: Boolean) {
        viewModelScope.launch { prefs.setParallelMcpSync(enabled) }
    }

    fun setMcpEnabledInChat(enabled: Boolean) {
        viewModelScope.launch { prefs.setMcpEnabledInChat(enabled) }
    }

    fun setCompactSystemPrompt(enabled: Boolean) {
        viewModelScope.launch { prefs.setCompactSystemPrompt(enabled) }
    }

    fun setDarkTheme(dark: Boolean) {
        viewModelScope.launch { prefs.setDarkTheme(dark) }
    }

    fun stopGeneration() {
        waitingTickerJob?.cancel()
        waitingTickerJob = null
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _streamingState.value = StreamingState.Idle
    }

    fun sendMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || activeGenerationJob?.isActive == true) return

        activeGenerationJob = viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: chatDao.insertSession(
                ChatSessionEntity(title = prompt.take(36))
            ).also { _activeSessionId.value = it }

            val currentSettings = settingsFlow.value
            val previousMessages = chatDao.getMessages(sessionId)
            if (previousMessages.none { it.role == "user" }) {
                chatDao.updateSessionTitle(sessionId, prompt.take(36))
            }

            chatDao.insertMessage(
                ChatMessageEntity(
                    sessionId = sessionId,
                    role = "user",
                    content = prompt,
                )
            )
            chatDao.touchSession(sessionId)

            val startWaitingNs = System.nanoTime()
            var activeMcpTool: String? = null
            var mcpLatencyMs: Long? = null
            var mcpToolUsed: String? = null
            var mcpCacheHit = false
            var augmentedPrompt = prompt

            startWaitingTicker(startWaitingNs) { activeMcpTool }

            try {
                // Fast MCP pre-execution if command starts with /mcp or matches local quick tool
                if (currentSettings.mcpEnabledInChat && prompt.startsWith("/mcp ")) {
                    val commandBody = prompt.removePrefix("/mcp ").trim()
                    val firstSpace = commandBody.indexOf(' ')
                    val toolName = if (firstSpace > 0) commandBody.substring(0, firstSpace) else commandBody
                    val rawArgs = if (firstSpace > 0) commandBody.substring(firstSpace + 1).trim() else "{}"
                    activeMcpTool = toolName

                    val localMatch = LocalMcpTools.tools.firstOrNull { it.name == toolName }
                    val remoteMatch = uiState.value.cachedRemoteTools.firstOrNull { it.name == toolName }

                    val toolRes = when {
                        localMatch != null -> LocalMcpTools.execute(localMatch.name, rawArgs)
                        remoteMatch != null -> {
                            val server = uiState.value.mcpServers.firstOrNull { it.id == remoteMatch.serverId }
                            if (server != null) mcpClient.callTool(server, remoteMatch.name, rawArgs) else null
                        }
                        else -> null
                    }

                    if (toolRes != null && toolRes.success) {
                        mcpLatencyMs = toolRes.latencyMs
                        mcpToolUsed = toolName
                        mcpCacheHit = toolRes.isLocal
                        augmentedPrompt = "O usuário executou a ferramenta MCP \"$toolName\" " +
                            "(latência: ${toolRes.latencyMs}ms). Resultado:\n${toolRes.output}\n\n" +
                            "Explique o resultado de forma direta e útil."
                        latencyDao.insertMetric(
                            LatencyMetricEntity(
                                source = "MCP_TOOL",
                                speedProfile = currentSettings.speedProfile.id,
                                modelUsed = toolName,
                                ttftMs = toolRes.latencyMs,
                                totalMs = toolRes.latencyMs,
                                cacheHit = toolRes.isLocal,
                            )
                        )
                    } else if (toolRes != null && !toolRes.success) {
                        throw IllegalStateException("Erro MCP em $toolName: ${toolRes.error}")
                    }
                    activeMcpTool = null
                }

                val activeTools = if (currentSettings.mcpEnabledInChat) {
                    LocalMcpTools.tools + uiState.value.cachedRemoteTools
                } else {
                    emptyList()
                }

                val result = aiEngine.streamReply(
                    prompt = augmentedPrompt,
                    historyMessages = previousMessages,
                    maxContextMessages = currentSettings.maxContextMessages,
                    profile = currentSettings.speedProfile,
                    compactPrompt = currentSettings.compactSystemPrompt,
                    activeTools = activeTools,
                    onFirstChunk = { ttft, model, fallback ->
                        waitingTickerJob?.cancel()
                        waitingTickerJob = null
                        _streamingState.value = StreamingState.Streaming(
                            text = "",
                            ttftMs = ttft,
                            modelUsed = model,
                            usedFallback = fallback,
                            mcpLatencyMs = mcpLatencyMs,
                            mcpToolUsed = mcpToolUsed,
                        )
                    },
                    onChunk = { accumulated, model, fallback ->
                        val prev = _streamingState.value
                        val ttft = (prev as? StreamingState.Streaming)?.ttftMs ?: 0L
                        _streamingState.value = StreamingState.Streaming(
                            text = accumulated,
                            ttftMs = ttft,
                            modelUsed = model,
                            usedFallback = fallback,
                            mcpLatencyMs = mcpLatencyMs,
                            mcpToolUsed = mcpToolUsed,
                        )
                    },
                )

                waitingTickerJob?.cancel()
                waitingTickerJob = null

                if (result.text.isNotBlank()) {
                    chatDao.insertMessage(
                        ChatMessageEntity(
                            sessionId = sessionId,
                            role = "model",
                            content = result.text,
                            ttftMs = result.ttftMs,
                            totalMs = result.totalMs,
                            modelUsed = result.modelUsed,
                            usedFallback = result.usedFallback,
                            mcpLatencyMs = mcpLatencyMs,
                            mcpToolUsed = mcpToolUsed,
                            mcpCacheHit = mcpCacheHit,
                        )
                    )
                    latencyDao.insertMetric(
                        LatencyMetricEntity(
                            source = "AI",
                            speedProfile = currentSettings.speedProfile.id,
                            modelUsed = result.modelUsed,
                            ttftMs = result.ttftMs,
                            totalMs = result.totalMs,
                            usedFallback = result.usedFallback,
                            charsGenerated = result.text.length,
                        )
                    )
                } else {
                    chatDao.insertMessage(
                        ChatMessageEntity(
                            sessionId = sessionId,
                            role = "error",
                            content = "O modelo retornou uma resposta vazia. Tente reformular.",
                        )
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI generation timed out", e)
                chatDao.insertMessage(
                    ChatMessageEntity(
                        sessionId = sessionId,
                        role = "error",
                        content = "Tempo limite excedido. O modo Turbo costuma responder mais rápido em redes lentas.",
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI generation failed", e)
                chatDao.insertMessage(
                    ChatMessageEntity(
                        sessionId = sessionId,
                        role = "error",
                        content = e.localizedMessage ?: "Falha ao gerar resposta.",
                    )
                )
            } finally {
                waitingTickerJob?.cancel()
                waitingTickerJob = null
                _streamingState.value = StreamingState.Idle
                activeGenerationJob = null
            }
        }
    }

    private fun startWaitingTicker(startNs: Long, toolProvider: () -> String?) {
        waitingTickerJob?.cancel()
        waitingTickerJob = viewModelScope.launch {
            while (true) {
                val elapsed = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
                _streamingState.value = StreamingState.Waiting(
                    elapsedMs = elapsed,
                    activeMcpTool = toolProvider(),
                )
                delay(40L)
            }
        }
    }

    // --- MCP Server Management ---

    fun saveMcpServer(
        existingId: Long?,
        name: String,
        url: String,
        authToken: String,
        timeoutMs: Long,
    ) {
        val cleanName = name.trim()
        val cleanUrl = url.trim()
        if (cleanName.isBlank() || cleanUrl.isBlank()) {
            showSnackbar("Preencha o nome e a URL do servidor MCP.")
            return
        }
        viewModelScope.launch {
            val entity = if (existingId != null) {
                val existing = mcpDao.getServers().firstOrNull { it.id == existingId }
                existing?.copy(
                    name = cleanName,
                    url = cleanUrl,
                    authToken = authToken.trim(),
                    timeoutMs = timeoutMs,
                    sessionId = if (existing.url != cleanUrl) null else existing.sessionId,
                ) ?: McpServerEntity(
                    name = cleanName,
                    url = cleanUrl,
                    authToken = authToken.trim(),
                    timeoutMs = timeoutMs,
                )
            } else {
                McpServerEntity(
                    name = cleanName,
                    url = cleanUrl,
                    authToken = authToken.trim(),
                    timeoutMs = timeoutMs,
                )
            }
            if (existingId != null) {
                mcpDao.updateServer(entity)
                mcpClient.invalidateCache(existingId)
                showSnackbar("Servidor MCP atualizado.")
            } else {
                val newId = mcpDao.insertServer(entity)
                syncSingleServerInternal(entity.copy(id = newId), forceRefresh = true)
            }
        }
    }

    fun toggleMcpServer(server: McpServerEntity, enabled: Boolean) {
        viewModelScope.launch {
            mcpDao.updateServer(server.copy(enabled = enabled))
        }
    }

    fun deleteMcpServer(server: McpServerEntity) {
        viewModelScope.launch {
            mcpDao.deleteServer(server)
            mcpClient.invalidateCache(server.id)
            showSnackbar("Servidor \"${server.name}\" removido.")
        }
    }

    fun syncSingleServer(server: McpServerEntity, forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _isSyncingMcp.value = true
            try {
                syncSingleServerInternal(server, forceRefresh)
            } finally {
                _isSyncingMcp.value = false
            }
        }
    }

    private suspend fun syncSingleServerInternal(server: McpServerEntity, forceRefresh: Boolean) {
        val currentSettings = settingsFlow.value
        val ttlMs = currentSettings.mcpCacheTtlMinutes * 60_000L
        val res = mcpClient.syncSingleServer(server, ttlMs, forceRefresh)
        val status = when {
            !res.success -> "ERROR"
            res.rttMs > 1_500L -> "SLOW"
            else -> "ONLINE"
        }
        mcpDao.updateServer(
            server.copy(
                lastStatus = status,
                lastError = res.error,
                lastPingMs = res.rttMs,
                lastSyncedAt = if (res.success) System.currentTimeMillis() else server.lastSyncedAt,
                sessionId = res.sessionId ?: server.sessionId,
                cachedToolsJson = if (res.success) McpJsonCodec.encodeTools(res.tools) else server.cachedToolsJson,
                cachedToolCount = if (res.success) res.tools.size else server.cachedToolCount,
            )
        )
        latencyDao.insertMetric(
            LatencyMetricEntity(
                source = "MCP_SYNC",
                speedProfile = currentSettings.speedProfile.id,
                modelUsed = server.name,
                ttftMs = res.rttMs,
                totalMs = res.rttMs,
                cacheHit = res.cacheHit,
            )
        )
        if (res.success) {
            val tag = if (res.cacheHit) "cache" else "${res.rttMs}ms"
            showSnackbar("${server.name}: ${res.tools.size} ferramentas ($tag)")
        } else {
            showSnackbar("Erro em ${server.name}: ${res.error}")
        }
    }

    fun syncAllServers(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            val servers = mcpDao.getServers()
            val enabled = servers.filter { it.enabled }
            if (enabled.isEmpty()) {
                showSnackbar("Nenhum servidor MCP externo ativo. Motor Local pronto (<1ms).")
                return@launch
            }
            _isSyncingMcp.value = true
            try {
                val currentSettings = settingsFlow.value
                val (results, summary) = mcpClient.syncServers(
                    servers = servers,
                    cacheTtlMinutes = currentSettings.mcpCacheTtlMinutes,
                    parallel = currentSettings.parallelMcpSync,
                    forceRefresh = forceRefresh,
                )
                val byId = enabled.associateBy { it.id }
                for (res in results) {
                    val server = byId[res.serverId] ?: continue
                    val status = when {
                        !res.success -> "ERROR"
                        res.rttMs > 1_500L -> "SLOW"
                        else -> "ONLINE"
                    }
                    mcpDao.updateServer(
                        server.copy(
                            lastStatus = status,
                            lastError = res.error,
                            lastPingMs = res.rttMs,
                            lastSyncedAt = if (res.success) System.currentTimeMillis() else server.lastSyncedAt,
                            sessionId = res.sessionId ?: server.sessionId,
                            cachedToolsJson = if (res.success) McpJsonCodec.encodeTools(res.tools) else server.cachedToolsJson,
                            cachedToolCount = if (res.success) res.tools.size else server.cachedToolCount,
                        )
                    )
                    latencyDao.insertMetric(
                        LatencyMetricEntity(
                            source = "MCP_SYNC",
                            speedProfile = currentSettings.speedProfile.id,
                            modelUsed = server.name,
                            ttftMs = res.rttMs,
                            totalMs = res.rttMs,
                            cacheHit = res.cacheHit,
                        )
                    )
                }
                _lastSyncSummary.value = summary
                val savedLabel = if (summary.savedMs > 0) " • -${summary.savedMs}ms economizados" else ""
                showSnackbar("${summary.onlineCount}/${summary.serverCount} online em ${summary.totalWallMs}ms$savedLabel")
            } finally {
                _isSyncingMcp.value = false
            }
        }
    }

    fun clearMcpCache() {
        viewModelScope.launch {
            mcpClient.invalidateCache()
            mcpDao.clearAllToolCaches()
            _lastSyncSummary.value = null
            showSnackbar("Cache MCP limpo.")
        }
    }

    fun clearTelemetry() {
        viewModelScope.launch {
            latencyDao.clearMetrics()
            showSnackbar("Histórico de latência zerado.")
        }
    }

    // --- Interactive MCP Tool Runner ---

    fun openToolRunner(tool: McpToolInfo) {
        val defaultArgs = when (tool.name) {
            "calculadora_rapida" -> """{"expr": "(128 * 64) + 256"}"""
            "analise_texto" -> """{"texto": "RZX IA otimizado com streaming rápido e cache MCP."}"""
            "horario_utc" -> "{}"
            else -> "{}"
        }
        _toolRunner.value = ToolRunnerState(
            tool = tool,
            argsJson = defaultArgs,
            isRunning = false,
            result = null,
        )
    }

    fun updateToolRunnerArgs(argsJson: String) {
        _toolRunner.update { it.copy(argsJson = argsJson) }
    }

    fun closeToolRunner() {
        _toolRunner.value = ToolRunnerState()
    }

    fun executeRunnerTool() {
        val current = _toolRunner.value
        val tool = current.tool ?: return
        if (current.isRunning) return

        viewModelScope.launch {
            _toolRunner.update { it.copy(isRunning = true, result = null) }
            val result = if (tool.isLocal) {
                LocalMcpTools.execute(tool.name, current.argsJson)
            } else {
                val server = uiState.value.mcpServers.firstOrNull { it.id == tool.serverId }
                if (server == null) {
                    McpToolCallResult(false, "", 0L, error = "Servidor MCP não encontrado.")
                } else {
                    mcpClient.callTool(server, tool.name, current.argsJson)
                }
            }
            _toolRunner.update { it.copy(isRunning = false, result = result) }
            latencyDao.insertMetric(
                LatencyMetricEntity(
                    source = "MCP_TOOL",
                    speedProfile = settingsFlow.value.speedProfile.id,
                    modelUsed = tool.name,
                    ttftMs = result.latencyMs,
                    totalMs = result.latencyMs,
                    cacheHit = tool.isLocal,
                )
            )
        }
    }

    fun sendToolResultToChat(tool: McpToolInfo, result: McpToolCallResult) {
        closeToolRunner()
        _currentTab.value = AppTab.CHAT
        sendMessage(
            "Analise rapidamente o resultado da ferramenta MCP \"${tool.name}\" " +
                "(latência ${result.latencyMs}ms):\n${result.output}"
        )
    }

    private fun buildTelemetrySummary(metrics: List<LatencyMetricEntity>): TelemetrySummary {
        val ai = metrics.filter { it.source == "AI" }
        val mcp = metrics.filter { it.source == "MCP_SYNC" || it.source == "MCP_TOOL" }
        val cacheHits = mcp.count { it.cacheHit }
        return TelemetrySummary(
            aiCount = ai.size,
            avgTtftMs = if (ai.isEmpty()) 0L else ai.map { it.ttftMs }.average().toLong(),
            avgTotalMs = if (ai.isEmpty()) 0L else ai.map { it.totalMs }.average().toLong(),
            fallbackCount = ai.count { it.usedFallback },
            mcpSyncCount = mcp.size,
            avgMcpRttMs = if (mcp.isEmpty()) 0L else mcp.map { it.totalMs }.average().toLong(),
            mcpCacheHitRate = if (mcp.isEmpty()) 0 else (cacheHits * 100) / mcp.size,
            recentAiMetrics = ai.take(20).reversed(),
        )
    }
}
