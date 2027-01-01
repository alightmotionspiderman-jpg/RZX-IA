package com.example.data.ai

import android.util.Log
import com.example.data.local.ChatMessageEntity
import com.example.data.mcp.McpToolInfo
import com.example.data.preferences.SpeedProfile
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "RzxAiEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class AiStreamResult(
    val text: String,
    val ttftMs: Long,
    val totalMs: Long,
    val modelUsed: String,
    val usedFallback: Boolean,
)

/**
 * Low-latency Firebase AI Logic streaming engine for RZX IA.
 * - Lazy model initialization with explicit thinkingConfig to prevent unbounded decoding latency.
 * - Windowed history trimming so prompt prefill stays fast even in long chats.
 * - Split-timeout automatic failover to gemini-3.5-flash-lite (MINIMAL thinking) on transient failures.
 * - Accurate TTFT and total duration telemetry.
 */
class RzxAiEngine {
    private val modelCache = mutableMapOf<String, GenerativeModel>()

    private fun buildSystemInstruction(compact: Boolean, tools: List<McpToolInfo>): Content {
        val base = if (compact) {
            "Você é RZX IA, um assistente técnico ultrarrápido e objetivo. " +
                "Responda sempre em português de forma direta, clara e estruturada, sem enrolação."
        } else {
            "Você é RZX IA, um assistente avançado focado em precisão, clareza e eficiência. " +
                "Responda sempre em português com explicações completas e exemplos práticos quando útil."
        }
        val toolIndex = if (tools.isNotEmpty()) {
            val summary = tools.take(20).joinToString("; ") { "${it.name}: ${it.description.take(60)}" }
            "\nFerramentas MCP ativas (use resultados fornecidos quando presentes): $summary"
        } else {
            ""
        }
        return content { text(base + toolIndex) }
    }

    private fun getModel(
        modelName: String,
        level: ThinkingLevel,
        compactPrompt: Boolean,
        activeTools: List<McpToolInfo>,
    ): GenerativeModel {
        val cacheKey = "$modelName|$level|$compactPrompt|${activeTools.joinToString(",") { it.name }}"
        return modelCache.getOrPut(cacheKey) {
            Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    thinkingConfig = thinkingConfig {
                        thinkingLevel = level
                    }
                },
                systemInstruction = buildSystemInstruction(compactPrompt, activeTools),
            )
        }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    /**
     * Streams a chat reply with real TTFT tracking, windowed context history,
     * and split-timeout failover when running hydrogen models.
     */
    suspend fun streamReply(
        prompt: String,
        historyMessages: List<ChatMessageEntity>,
        maxContextMessages: Int,
        profile: SpeedProfile,
        compactPrompt: Boolean,
        activeTools: List<McpToolInfo>,
        onFirstChunk: (ttftMs: Long, modelUsed: String, usedFallback: Boolean) -> Unit,
        onChunk: (accumulatedText: String, modelUsed: String, usedFallback: Boolean) -> Unit,
    ): AiStreamResult {
        val trimmedHistory = historyMessages
            .filter { it.role == "user" || it.role == "model" }
            .takeLast(maxContextMessages.coerceIn(2, 24))
            .map { msg ->
                content(role = msg.role) { text(msg.content) }
            }

        val primaryConfig: Pair<String, ThinkingLevel> = when (profile) {
            // gemini-3.5-flash-lite supports MINIMAL thinking for fastest TTFT
            SpeedProfile.TURBO -> "gemini-3.5-flash-lite" to ThinkingLevel.MINIMAL
            // gemini-4-hydrogen rejects MINIMAL with HTTP 400; use LOW for fast balanced reasoning
            SpeedProfile.BALANCED -> "gemini-4-hydrogen" to ThinkingLevel.LOW
            SpeedProfile.DEEP -> "gemini-4-hydrogen" to ThinkingLevel.MEDIUM
        }

        val primaryModel = getModel(
            modelName = primaryConfig.first,
            level = primaryConfig.second,
            compactPrompt = compactPrompt,
            activeTools = activeTools,
        )

        val fallbackModel = if (primaryConfig.first != "gemini-3.5-flash-lite") {
            getModel(
                modelName = "gemini-3.5-flash-lite",
                level = ThinkingLevel.MINIMAL,
                compactPrompt = compactPrompt,
                activeTools = activeTools,
            )
        } else {
            null
        }

        val overallStartNs = System.nanoTime()

        suspend fun executeAttempt(
            model: GenerativeModel,
            modelName: String,
            isFallback: Boolean,
        ): AiStreamResult {
            val chat = model.startChat(history = trimmedHistory)
            val buffer = StringBuilder()
            var ttftMs: Long? = null

            chat.sendMessageStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    if (ttftMs == null) {
                        ttftMs = ((System.nanoTime() - overallStartNs) / 1_000_000L).coerceAtLeast(1L)
                        onFirstChunk(ttftMs, modelName, isFallback)
                    }
                    buffer.append(delta)
                    onChunk(buffer.toString(), modelName, isFallback)
                }
            }

            val totalMs = ((System.nanoTime() - overallStartNs) / 1_000_000L).coerceAtLeast(1L)
            return AiStreamResult(
                text = buffer.toString(),
                ttftMs = ttftMs ?: totalMs,
                totalMs = totalMs,
                modelUsed = modelName,
                usedFallback = isFallback,
            )
        }

        try {
            val timeout = if (fallbackModel != null) PRIMARY_TIMEOUT_MS else 45_000L
            return withTimeout(timeout) {
                executeAttempt(primaryModel, primaryConfig.first, isFallback = false)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (fallbackModel == null) throw e
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (fallbackModel == null || !isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model transient failure; falling back to flash-lite", e)
        }

        return withTimeout(FALLBACK_TIMEOUT_MS) {
            executeAttempt(fallbackModel, "gemini-3.5-flash-lite", isFallback = true)
        }
    }
}
