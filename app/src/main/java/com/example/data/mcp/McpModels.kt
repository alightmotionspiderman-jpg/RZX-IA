package com.example.data.mcp

import org.json.JSONArray
import org.json.JSONObject

data class McpToolInfo(
    val serverId: Long,
    val serverName: String,
    val name: String,
    val description: String,
    val inputSchemaJson: String = "{}",
    val isLocal: Boolean = false,
)

data class McpServerSyncResult(
    val serverId: Long,
    val success: Boolean,
    val rttMs: Long,
    val tools: List<McpToolInfo>,
    val sessionId: String? = null,
    val cacheHit: Boolean = false,
    val error: String? = null,
)

data class McpBatchSyncSummary(
    val totalWallMs: Long,
    val sequentialEstimatedMs: Long,
    val serverCount: Int,
    val onlineCount: Int,
    val cacheHits: Int,
    val totalTools: Int,
    val parallelUsed: Boolean,
) {
    val savedMs: Long get() = (sequentialEstimatedMs - totalWallMs).coerceAtLeast(0L)
}

data class McpToolCallResult(
    val success: Boolean,
    val output: String,
    val latencyMs: Long,
    val isLocal: Boolean = false,
    val error: String? = null,
)

object McpJsonCodec {
    fun encodeTools(tools: List<McpToolInfo>): String {
        val arr = JSONArray()
        for (tool in tools) {
            arr.put(
                JSONObject().apply {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("inputSchema", tool.inputSchemaJson)
                }
            )
        }
        return arr.toString()
    }

    fun decodeTools(serverId: Long, serverName: String, json: String): List<McpToolInfo> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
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
                                inputSchemaJson = obj.optString("inputSchema", "{}"),
                                isLocal = false,
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}

/**
 * Built-in zero-network-latency MCP-compatible diagnostic tools.
 * Runs locally in sub-millisecond time so users can benchmark MCP tool dispatch
 * and execute useful utilities directly inside RZX IA even without external servers.
 */
object LocalMcpTools {
    const val LOCAL_SERVER_ID = -1L
    const val LOCAL_SERVER_NAME = "Motor Local RZX"

    val tools: List<McpToolInfo> = listOf(
        McpToolInfo(
            serverId = LOCAL_SERVER_ID,
            serverName = LOCAL_SERVER_NAME,
            name = "calculadora_rapida",
            description = "Avalia expressões matemáticas (+, -, *, /, parênteses) instantaneamente.",
            inputSchemaJson = """{"type":"object","properties":{"expr":{"type":"string","description":"Ex: (125 * 8) / 4"}},"required":["expr"]}""",
            isLocal = true,
        ),
        McpToolInfo(
            serverId = LOCAL_SERVER_ID,
            serverName = LOCAL_SERVER_NAME,
            name = "horario_utc",
            description = "Retorna data/hora UTC e epoch atual em milissegundos.",
            inputSchemaJson = """{"type":"object","properties":{}}""",
            isLocal = true,
        ),
        McpToolInfo(
            serverId = LOCAL_SERVER_ID,
            serverName = LOCAL_SERVER_NAME,
            name = "analise_texto",
            description = "Conta caracteres, palavras, linhas e estima tokens de um prompt.",
            inputSchemaJson = """{"type":"object","properties":{"texto":{"type":"string","description":"Texto para medir"}},"required":["texto"]}""",
            isLocal = true,
        ),
    )

    fun execute(toolName: String, argsJson: String): McpToolCallResult {
        val startNs = System.nanoTime()
        return runCatching {
            val args = if (argsJson.isBlank()) JSONObject() else JSONObject(argsJson)
            val output = when (toolName) {
                "calculadora_rapida" -> {
                    val expr = args.optString("expr").ifBlank {
                        return McpToolCallResult(
                            success = false,
                            output = "",
                            latencyMs = elapsedMs(startNs),
                            isLocal = true,
                            error = "Informe o parâmetro \"expr\".",
                        )
                    }
                    val value = FastMathParser.evaluate(expr)
                    val formatted = if (value % 1.0 == 0.0 && value in -1e15..1e15) {
                        value.toLong().toString()
                    } else {
                        "%.6f".format(value).trimEnd('0').trimEnd('.')
                    }
                    JSONObject().apply {
                        put("expr", expr)
                        put("resultado", formatted)
                    }.toString(2)
                }

                "horario_utc" -> {
                    val now = System.currentTimeMillis()
                    val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                        timeZone = java.util.TimeZone.getTimeZone("UTC")
                    }.format(java.util.Date(now))
                    JSONObject().apply {
                        put("utc", iso)
                        put("epochMs", now)
                    }.toString(2)
                }

                "analise_texto" -> {
                    val texto = args.optString("texto")
                    val words = if (texto.isBlank()) 0 else texto.trim().split(Regex("\\s+")).size
                    val lines = if (texto.isEmpty()) 0 else texto.lines().size
                    val estimatedTokens = ((texto.length + 3) / 4).coerceAtLeast(if (texto.isBlank()) 0 else 1)
                    JSONObject().apply {
                        put("caracteres", texto.length)
                        put("palavras", words)
                        put("linhas", lines)
                        put("tokensEstimados", estimatedTokens)
                    }.toString(2)
                }

                else -> error("Ferramenta local desconhecida: $toolName")
            }
            McpToolCallResult(
                success = true,
                output = output,
                latencyMs = elapsedMs(startNs),
                isLocal = true,
            )
        }.getOrElse { e ->
            McpToolCallResult(
                success = false,
                output = "",
                latencyMs = elapsedMs(startNs),
                isLocal = true,
                error = e.message ?: "Erro ao executar ferramenta local.",
            )
        }
    }

    private fun elapsedMs(startNs: Long): Long = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
}

private object FastMathParser {
    fun evaluate(expression: String): Double = Parser(expression.replace(",", ".")).parse()

    private class Parser(private val cleaned: String) {
        private var pos = 0

        fun parse(): Double {
            val result = parseExpression()
            skipWs()
            require(pos == cleaned.length) { "Caractere inesperado na posição $pos" }
            return result
        }

        private fun skipWs() {
            while (pos < cleaned.length && cleaned[pos].isWhitespace()) pos++
        }

        private fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                skipWs()
                x = when {
                    pos < cleaned.length && cleaned[pos] == '+' -> { pos++; x + parseTerm() }
                    pos < cleaned.length && cleaned[pos] == '-' -> { pos++; x - parseTerm() }
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                skipWs()
                x = when {
                    pos < cleaned.length && cleaned[pos] == '*' -> { pos++; x * parseFactor() }
                    pos < cleaned.length && cleaned[pos] == '/' -> { pos++; x / parseFactor() }
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            skipWs()
            if (pos < cleaned.length && cleaned[pos] == '+') { pos++; return parseFactor() }
            if (pos < cleaned.length && cleaned[pos] == '-') { pos++; return -parseFactor() }
            if (pos < cleaned.length && cleaned[pos] == '(') {
                pos++
                val v = parseExpression()
                skipWs()
                if (pos < cleaned.length && cleaned[pos] == ')') pos++
                return v
            }
            val start = pos
            while (pos < cleaned.length && (cleaned[pos].isDigit() || cleaned[pos] == '.')) pos++
            require(start < pos) { "Expressão inválida na posição $pos" }
            return cleaned.substring(start, pos).toDouble()
        }
    }
}
