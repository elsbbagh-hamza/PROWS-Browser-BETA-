package com.example.security

import java.net.URI

sealed interface SanitizedQueryResult {
    data class Valid(val query: String, val wasTruncated: Boolean = false) : SanitizedQueryResult
    data class Invalid(val reason: String) : SanitizedQueryResult
}

object InputSanitizer {
    const val MAX_QUERY_LENGTH = 250

    private val CONTROL_CHARS_REGEX = Regex("[\\u0000-\\u001F\\u007F]")
    private val HTML_TAG_REGEX = Regex("<[^>]*>")
    private val MULTI_WHITESPACE_REGEX = Regex("\\s+")
    private val SCRIPT_PROTOCOL_REGEX = Regex("(?i)\\b(javascript|vbscript|data|file|intent)\\s*:")

    fun sanitizeQuery(raw: String): SanitizedQueryResult {
        val withoutControl = raw.replace(CONTROL_CHARS_REGEX, " ")
        val withoutTags = withoutControl.replace(HTML_TAG_REGEX, " ")
        val withoutProtocols = withoutTags.replace(SCRIPT_PROTOCOL_REGEX, "")
        val normalized = withoutProtocols.replace(MULTI_WHITESPACE_REGEX, " ").trim()

        if (normalized.isBlank()) {
            return SanitizedQueryResult.Invalid("Please enter a search query.")
        }

        val truncated = normalized.length > MAX_QUERY_LENGTH
        val finalQuery = if (truncated) {
            normalized.take(MAX_QUERY_LENGTH).trimEnd()
        } else {
            normalized
        }

        if (finalQuery.isBlank()) {
            return SanitizedQueryResult.Invalid("Please enter a valid search query.")
        }

        return SanitizedQueryResult.Valid(query = finalQuery, wasTruncated = truncated)
    }

    fun sanitizeDisplayText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val noTags = raw
            .replace(CONTROL_CHARS_REGEX, " ")
            .replace(HTML_TAG_REGEX, "")
        val decoded = noTags
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
        return decoded.replace(MULTI_WHITESPACE_REGEX, " ").trim()
    }

    fun sanitizeWebUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().replace(CONTROL_CHARS_REGEX, "")
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "https" && scheme != "http") return null
            val host = uri.host?.lowercase() ?: return null
            if (host.isBlank()) return null
            trimmed
        } catch (_: Exception) {
            null
        }
    }

    fun sanitizeHttpsImageUrl(raw: String?): String? {
        val validUrl = sanitizeWebUrl(raw) ?: return null
        return try {
            val uri = URI(validUrl)
            if (uri.scheme?.lowercase() == "https") validUrl else null
        } catch (_: Exception) {
            null
        }
    }

    fun extractDomain(url: String): String {
        return try {
            val host = URI(url).host?.lowercase() ?: return url
            host.removePrefix("www.")
        } catch (_: Exception) {
            url
        }
    }
}
