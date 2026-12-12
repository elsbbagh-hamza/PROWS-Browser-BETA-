package com.example.data.repository

import android.util.Log
import com.example.model.AiMessage
import com.example.model.Citation
import com.example.model.SearchBundle
import com.example.security.InputSanitizer
import com.example.security.SanitizedQueryResult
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
import java.util.UUID

private const val TAG = "FirebaseAiRepository"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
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

private val CITATION_INDEX_REGEX = Regex("\\[(\\d+)]")

class FirebaseAiRepository : AiRepository {

    private val sharedSystemInstruction: Content by lazy {
        content {
            text(
                """
                You are ProwsAI Assistant, a concise and accurate search synthesis assistant.
                Rules:
                1. Answer strictly using the live web search sources provided in the prompt.
                2. Never fabricate facts, URLs, or citations outside the provided sources.
                3. Cite claims inline using bracketed source numbers like [1], [2] corresponding to the numbered sources.
                4. If the provided sources do not contain enough information, clearly state what is missing.
                5. Keep answers well-structured, concise, and factual.
                """.trimIndent(),
            )
        }
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = sharedSystemInstruction,
        )

    private val primaryModel by lazy {
        // gemini-4-hydrogen requires ThinkingLevel.LOW or higher; MINIMAL throws HTTP 400.
        createModel(modelName = PRIMARY_MODEL, level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel(modelName = FALLBACK_MODEL, level = ThinkingLevel.MINIMAL)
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

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ($PRIMARY_MODEL) timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ($PRIMARY_MODEL) hit transient failure; falling back to $FALLBACK_MODEL", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    override suspend fun synthesizeSearchAnswer(
        query: String,
        bundle: SearchBundle,
        onPartial: (String) -> Unit,
    ): AiMessage {
        val citations = CitationExtractor.extract(bundle, maxItems = 6)
        if (citations.isEmpty()) {
            return AiMessage(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = "No live search results were returned for \"$query\", so Gemini cannot synthesize a grounded answer.",
                citations = emptyList(),
                isPlaceholder = false,
            )
        }

        val prompt = buildString {
            appendLine("Search query: \"$query\"")
            appendLine("Category: ${bundle.category.label}")
            appendLine()
            appendLine("Live search sources:")
            citations.forEach { c ->
                appendLine("[${c.index}] ${c.title} (${c.domain})")
                appendLine("URL: ${c.url}")
                if (c.snippet.isNotBlank()) {
                    appendLine("Snippet: ${c.snippet}")
                }
                appendLine()
            }
            appendLine("Synthesize a concise, helpful answer grounded strictly in these sources with inline citations like [1], [2].")
        }

        val fullText = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartial(buffer.toString())
                }
            }
            buffer.toString().trim()
        }

        if (fullText.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }

        val usedCitations = filterReferencedCitations(fullText, citations)

        return AiMessage(
            id = UUID.randomUUID().toString(),
            isUser = false,
            text = fullText,
            citations = usedCitations,
            isPlaceholder = false,
        )
    }

    override suspend fun answerFollowUp(
        followUpPrompt: String,
        bundle: SearchBundle,
        history: List<AiMessage>,
        onPartial: (String) -> Unit,
    ): AiMessage {
        val cleanPrompt = when (val sanitized = InputSanitizer.sanitizeQuery(followUpPrompt)) {
            is SanitizedQueryResult.Invalid -> throw IllegalArgumentException(sanitized.reason)
            is SanitizedQueryResult.Valid -> sanitized.query
        }

        val citations = CitationExtractor.extract(bundle, maxItems = 8)
        if (citations.isEmpty()) {
            return AiMessage(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = "No live search results are available for \"${bundle.query}\" to answer \"$cleanPrompt\".",
                citations = emptyList(),
                isPlaceholder = false,
            )
        }

        val chatHistory = buildList {
            add(
                content("user") {
                    text(
                        buildString {
                            appendLine("Original search query: \"${bundle.query}\"")
                            appendLine("Available live search sources:")
                            citations.forEach { c ->
                                appendLine("[${c.index}] ${c.title} (${c.domain}) - ${c.url}")
                                if (c.snippet.isNotBlank()) appendLine("Snippet: ${c.snippet}")
                            }
                        },
                    )
                },
            )
            history.forEach { msg ->
                val role = if (msg.isUser) "user" else "model"
                add(content(role) { text(msg.text) })
            }
        }

        val fullReply = runWithFallback { model ->
            val chat = model.startChat(history = chatHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(
                "Answer this follow-up strictly using the numbered search sources above and cite them as [1], [2]: $cleanPrompt",
            ).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartial(buffer.toString())
                }
            }
            buffer.toString().trim()
        }

        if (fullReply.isBlank()) {
            throw IllegalStateException("Gemini returned an empty follow-up response.")
        }

        val usedCitations = filterReferencedCitations(fullReply, citations)

        return AiMessage(
            id = UUID.randomUUID().toString(),
            isUser = false,
            text = fullReply,
            citations = usedCitations,
            isPlaceholder = false,
        )
    }

    private fun filterReferencedCitations(
        text: String,
        allCitations: List<Citation>,
    ): List<Citation> {
        val referencedIndices = CITATION_INDEX_REGEX.findAll(text)
            .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
            .toSet()
        val matched = allCitations.filter { it.index in referencedIndices }
        return matched.ifEmpty { allCitations }
    }
}
