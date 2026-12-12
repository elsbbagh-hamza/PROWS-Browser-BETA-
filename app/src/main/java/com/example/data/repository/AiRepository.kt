package com.example.data.repository

import com.example.model.AiMessage
import com.example.model.Citation
import com.example.model.SearchBundle
import com.example.model.SearchCategory
import com.example.security.InputSanitizer
import com.example.security.SanitizedQueryResult
import java.util.UUID

interface AiRepository {
    suspend fun synthesizeSearchAnswer(
        query: String,
        bundle: SearchBundle,
        onPartial: (String) -> Unit = {},
    ): AiMessage

    suspend fun answerFollowUp(
        followUpPrompt: String,
        bundle: SearchBundle,
        history: List<AiMessage>,
        onPartial: (String) -> Unit = {},
    ): AiMessage
}

object CitationExtractor {
    fun extract(bundle: SearchBundle, maxItems: Int = 6): List<Citation> {
        return when (bundle.category) {
            SearchCategory.ALL -> bundle.webResults.take(maxItems).mapIndexed { idx, item ->
                Citation(
                    index = idx + 1,
                    title = item.title,
                    url = item.url,
                    domain = item.domain,
                    snippet = item.description,
                )
            }
            SearchCategory.NEWS -> bundle.newsResults.take(maxItems).mapIndexed { idx, item ->
                Citation(
                    index = idx + 1,
                    title = item.title,
                    url = item.url,
                    domain = item.domain,
                    snippet = item.description,
                )
            }
            SearchCategory.VIDEOS -> bundle.videoResults.take(maxItems).mapIndexed { idx, item ->
                Citation(
                    index = idx + 1,
                    title = item.title,
                    url = item.url,
                    domain = item.domain,
                    snippet = item.description.ifBlank {
                        listOfNotNull(item.publisher, item.duration, item.age).joinToString(" • ")
                    },
                )
            }
            SearchCategory.IMAGES -> bundle.imageResults.take(maxItems).mapIndexed { idx, item ->
                Citation(
                    index = idx + 1,
                    title = item.title,
                    url = item.pageUrl,
                    domain = item.domain,
                    snippet = "Image source on ${item.domain}",
                )
            }
        }
    }
}

/**
 * Deterministic fallback/test implementation of AiRepository grounded in live search results.
 */
class PlaceholderAiRepository : AiRepository {

    override suspend fun synthesizeSearchAnswer(
        query: String,
        bundle: SearchBundle,
        onPartial: (String) -> Unit,
    ): AiMessage {
        val citations = CitationExtractor.extract(bundle)
        if (citations.isEmpty()) {
            return AiMessage(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = "No live search results were returned for \"$query\", so no grounded summary or citations can be generated.",
                citations = emptyList(),
                isPlaceholder = true,
            )
        }

        val summaryLines = buildString {
            appendLine("Summary for \"$query\" (from ${citations.size} live sources):")
            appendLine()
            citations.forEach { citation ->
                val detail = citation.snippet.ifBlank { citation.title }
                appendLine("• [${citation.index}] ${citation.domain}: $detail")
            }
        }.trim()

        return AiMessage(
            id = UUID.randomUUID().toString(),
            isUser = false,
            text = summaryLines,
            citations = citations,
            isPlaceholder = true,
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

        val allCitations = CitationExtractor.extract(bundle, maxItems = 8)
        if (allCitations.isEmpty()) {
            return AiMessage(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = "There are no live search results loaded for \"${bundle.query}\" to answer \"$cleanPrompt\".",
                citations = emptyList(),
                isPlaceholder = true,
            )
        }

        val keywords = cleanPrompt.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }
            .toSet()

        val rankedCitations = if (keywords.isEmpty()) {
            allCitations.take(3)
        } else {
            allCitations.sortedByDescending { citation ->
                val haystack = "${citation.title} ${citation.snippet} ${citation.domain}".lowercase()
                keywords.count { kw -> kw in haystack }
            }.take(4)
        }

        val reply = buildString {
            appendLine("Follow-up for \"$cleanPrompt\":")
            appendLine()
            rankedCitations.forEach { citation ->
                val snippet = citation.snippet.ifBlank { citation.title }
                appendLine("• [${citation.index}] ${citation.title} (${citation.domain}) — $snippet")
            }
        }.trim()

        return AiMessage(
            id = UUID.randomUUID().toString(),
            isUser = false,
            text = reply,
            citations = rankedCitations,
            isPlaceholder = true,
        )
    }
}
