package com.example.data.mcp

import android.util.Log
import com.example.data.local.McpServerEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "McpClient"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/**
 * High-efficiency MCP (Model Context Protocol) JSON-RPC 2.0 client over Streamable HTTP / SSE.
 * Optimizations:
 * - Shared OkHttpClient with HTTP/2 multiplexing and persistent connection pool (keep-alive 5m).
 * - In-memory TTL tool cache to eliminate redundant round-trips on every prompt.
 * - Parallel multi-server sync with strict per-server timeouts so one slow server never blocks others.
 * - Session-ID reuse (Mcp-Session-Id) to skip repeated initialize handshakes.
 */
class McpClient {
    private val requestId = AtomicInteger(1)

    private data class CacheEntry(
        val tools: List<McpToolInfo>,
        val expiresAtMs: Long,
        val sessionId: String?,
    )

    private val memoryCache = ConcurrentHashMap<Long, CacheEntry>()

    // Shared HTTP/2 connection-pooled client for low-latency MCP RPCs
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .build()

    private fun clientForTimeout(timeoutMs: Long): OkHttpClient {
        val clamped = timeoutMs.coerceIn(2_500L, 30_000L)
        return baseClient.newBuilder()
            .connectTimeout((clamped / 2).coerceAtLeast(2_000L), TimeUnit.MILLISECONDS)
            .readTimeout(clamped, TimeUnit.MILLISECONDS)
            .writeTimeout(clamped, TimeUnit.MILLISECONDS)
            .callTimeout(clamped, TimeUnit.MILLISECONDS)
            .build()
    }

    fun invalidateCache(serverId: Long? = null) {
        if (serverId == null) memoryCache.clear() else memoryCache.remove(serverId)
    }

    fun getCachedTools(server: McpServerEntity, ttlMs: Long): List<McpToolInfo>? {
        val now = System.currentTimeMillis()
        memoryCache[server.id]?.let { entry ->
            if (now < entry.expiresAtMs) return entry.tools
        }
        val lastSync = server.lastSyncedAt
        if (lastSync != null && now - lastSync < ttlMs && server.cachedToolsJson.isNotBlank()) {
            val decoded = McpJsonCodec.decodeTools(server.id, server.name, server.cachedToolsJson)
            if (decoded.isNotEmpty() || server.cachedToolCount == 0) {
                memoryCache[server.id] = CacheEntry(
                    tools = decoded,
                    expiresAtMs = lastSync + ttlMs,
                    sessionId = server.sessionId,
                )
                return decoded
            }
        }
        return null
    }

    suspend fun syncServers(
        servers: List<McpServerEntity>,
        cacheTtlMinutes: Int,
        parallel: Boolean,
        forceRefresh: Boolean,
    ): Pair<List<McpServerSyncResult>, McpBatchSyncSummary> = withContext(Dispatchers.IO) {
        val enabled = servers.filter { it.enabled }
        val ttlMs = cacheTtlMinutes.coerceAtLeast(1) * 60_000L
        val wallStartNs = System.nanoTime()

        val results = if (parallel && enabled.size > 1) {
            coroutineScope {
                enabled.map { server ->
                    async {
                        syncSingleServer(server, ttlMs, forceRefresh)
                    }
                }.awaitAll()
            }
        } else {
            enabled.map { server ->
                syncSingleServer(server, ttlMs, forceRefresh)
            }
        }

        val totalWallMs = ((System.nanoTime() - wallStartNs) / 1_000_000L).coerceAtLeast(0L)
        val seqEstimatedMs = results.sumOf { it.rttMs }
        val summary = McpBatchSyncSummary(
            totalWallMs = totalWallMs,
            sequentialEstimatedMs = seqEstimatedMs,
            serverCount = enabled.size,
            onlineCount = results.count { it.success },
            cacheHits = results.count { it.cacheHit },
            totalTools = results.sumOf { it.tools.size },
            parallelUsed = parallel && enabled.size > 1,
        )
        results to summary
    }

    suspend fun syncSingleServer(
        server: McpServerEntity,
        ttlMs: Long,
        forceRefresh: Boolean,
    ): McpServerSyncResult = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()

        if (!forceRefresh) {
            val cached = getCachedTools(server, ttlMs)
            if (cached != null) {
                return@withContext McpServerSyncResult(
                    serverId = server.id,
                    success = true,
                    rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L),
                    tools = cached,
                    sessionId = memoryCache[server.id]?.sessionId ?: server.sessionId,
                    cacheHit = true,
                )
            }
        }

        try {
            val client = clientForTimeout(server.timeoutMs)
            var activeSessionId = memoryCache[server.id]?.sessionId ?: server.sessionId

            // Initialize handshake only if no session ID is cached yet
            if (activeSessionId.isNullOrBlank()) {
                val initPayload = JSONObject().apply {
                    put("jsonrpc", "2.0")
                    put("id", requestId.getAndIncrement())
                    put("method", "initialize")
                    put(
                        "params",
                        JSONObject().apply {
                            put("protocolVersion", "2025-03-26")
                            put("capabilities", JSONObject())
                            put(
                                "clientInfo",
                                JSONObject().apply {
                                    put("name", "RZX-IA-Android")
                                    put("version", "1.0.0")
                                }
                            )
                        }
                    )
                }
                val initRes = postJsonRpc(client, server, initPayload, activeSessionId)
                if (!initRes.sessionId.isNullOrBlank()) {
                    activeSessionId = initRes.sessionId
                }
                // Fire-and-forget initialized notification (best effort)
                runCatching {
                    val notif = JSONObject().apply {
                        put("jsonrpc", "2.0")
                        put("method", "notifications/initialized")
                    }
                    postJsonRpc(client, server, notif, activeSessionId, expectBody = false)
                }
            }

            // Fetch tools/list (reusing HTTP/2 connection + session)
            val listPayload = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", requestId.getAndIncrement())
                put("method", "tools/list")
                put("params", JSONObject())
            }
            val listRes = postJsonRpc(client, server, listPayload, activeSessionId)
            val tools = parseToolsList(server.id, server.name, listRes.json)
            val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

            memoryCache[server.id] = CacheEntry(
                tools = tools,
                expiresAtMs = System.currentTimeMillis() + ttlMs,
                sessionId = listRes.sessionId ?: activeSessionId,
            )

            McpServerSyncResult(
                serverId = server.id,
                success = true,
                rttMs = rttMs,
                tools = tools,
                sessionId = listRes.sessionId ?: activeSessionId,
                cacheHit = false,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            Log.w(TAG, "MCP sync failed for ${server.name} (${server.url})", e)
            McpServerSyncResult(
                serverId = server.id,
                success = false,
                rttMs = rttMs,
                tools = emptyList(),
                error = friendlyMcpError(e),
            )
        }
    }

    suspend fun callTool(
        server: McpServerEntity,
        toolName: String,
        argumentsJson: String,
    ): McpToolCallResult = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        try {
            val argsObj = if (argumentsJson.isBlank()) JSONObject() else JSONObject(argumentsJson)
            val client = clientForTimeout(server.timeoutMs)
            val activeSessionId = memoryCache[server.id]?.sessionId ?: server.sessionId

            val payload = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", requestId.getAndIncrement())
                put("method", "tools/call")
                put(
                    "params",
                    JSONObject().apply {
                        put("name", toolName)
                        put("arguments", argsObj)
                    }
                )
            }

            val res = postJsonRpc(client, server, payload, activeSessionId)
            val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val output = extractToolCallOutput(res.json)

            McpToolCallResult(
                success = true,
                output = output,
                latencyMs = latencyMs,
                isLocal = false,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            Log.e(TAG, "MCP tool call failed: $toolName on ${server.name}", e)
            McpToolCallResult(
                success = false,
                output = "",
                latencyMs = latencyMs,
                isLocal = false,
                error = friendlyMcpError(e),
            )
        }
    }

    private data class RpcResponse(
        val json: JSONObject?,
        val sessionId: String?,
    )

    private fun postJsonRpc(
        client: OkHttpClient,
        server: McpServerEntity,
        payload: JSONObject,
        sessionId: String?,
        expectBody: Boolean = true,
    ): RpcResponse {
        val requestBuilder = Request.Builder()
            .url(server.url.trim())
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json, text/event-stream")
            .header("Content-Type", "application/json")
            .header("Connection", "keep-alive")

        if (!sessionId.isNullOrBlank()) {
            requestBuilder.header("Mcp-Session-Id", sessionId)
        }
        if (server.authToken.isNotBlank()) {
            val token = server.authToken.trim()
            val headerVal = if (token.startsWith("Bearer ", ignoreCase = true)) token else "Bearer $token"
            requestBuilder.header("Authorization", headerVal)
        }

        client.newCall(requestBuilder.build()).execute().use { response ->
            val respSession = response.header("Mcp-Session-Id") ?: sessionId
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: ${response.message.ifBlank { "erro do servidor MCP" }}")
            }
            if (!expectBody || response.code == 202 || response.code == 204) {
                return RpcResponse(null, respSession)
            }
            val rawBody = response.body?.string().orEmpty().trim()
            if (rawBody.isEmpty()) return RpcResponse(null, respSession)

            val contentType = response.header("Content-Type").orEmpty()
            val jsonText = if (contentType.contains("text/event-stream", ignoreCase = true) || rawBody.startsWith("data:") || rawBody.startsWith("event:")) {
                extractLastSseDataJson(rawBody)
            } else {
                rawBody
            }
            val parsed = JSONObject(jsonText)
            if (parsed.has("error") && !parsed.isNull("error")) {
                val errObj = parsed.optJSONObject("error")
                val errMsg = errObj?.optString("message") ?: parsed.optString("error")
                throw IOException("JSON-RPC erro: $errMsg")
            }
            return RpcResponse(parsed, respSession)
        }
    }

    private fun extractLastSseDataJson(sseBody: String): String {
        val dataLines = mutableListOf<String>()
        val currentBlock = StringBuilder()
        for (line in sseBody.lineSequence()) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("data:") -> {
                    val data = trimmed.removePrefix("data:").trim()
                    if (data.isNotEmpty() && data != "[DONE]") {
                        currentBlock.append(data)
                    }
                }
                trimmed.isEmpty() && currentBlock.isNotEmpty() -> {
                    dataLines.add(currentBlock.toString())
                    currentBlock.clear()
                }
            }
        }
        if (currentBlock.isNotEmpty()) {
            dataLines.add(currentBlock.toString())
        }
        return dataLines.lastOrNull() ?: throw IOException("Resposta SSE vazia do servidor MCP")
    }

    private fun parseToolsList(serverId: Long, serverName: String, json: JSONObject?): List<McpToolInfo> {
        val result = json?.optJSONObject("result") ?: return emptyList()
        val arr = result.optJSONArray("tools") ?: JSONArray()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name")
                if (name.isNotBlank()) {
                    add(
                        McpToolInfo(
                            serverId = serverId,
                            serverName = serverName,
                            name = name,
                            description = obj.optString("description"),
                            inputSchemaJson = obj.optJSONObject("inputSchema")?.toString() ?: "{}",
                            isLocal = false,
                        )
                    )
                }
            }
        }
    }

    private fun extractToolCallOutput(json: JSONObject?): String {
        val result = json?.optJSONObject("result") ?: return "{}"
        val content = result.optJSONArray("content")
        if (content != null && content.length() > 0) {
            val parts = mutableListOf<String>()
            for (i in 0 until content.length()) {
                val item = content.optJSONObject(i) ?: continue
                when {
                    item.has("text") -> parts.add(item.optString("text"))
                    else -> parts.add(item.toString(2))
                }
            }
            return parts.joinToString("\n")
        }
        return result.toString(2)
    }

    private fun friendlyMcpError(e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            msg.contains("timeout", ignoreCase = true) || e is java.net.SocketTimeoutException ->
                "Tempo esgotado ao conectar no servidor MCP."
            e is java.net.UnknownHostException ->
                "Endereço MCP não encontrado. Verifique a URL."
            e is java.net.ConnectException ->
                "Conexão recusada pelo servidor MCP."
            msg.contains("CLEARTEXT", ignoreCase = true) ->
                "Use HTTPS para servidores externos (HTTP permitido apenas em localhost/10.0.2.2)."
            else -> msg.ifBlank { "Falha de comunicação MCP." }
        }
    }
}
