package com.example.data.repository

import android.util.Log
import com.example.data.remote.FirecrawlNetworkClient
import com.example.data.remote.FirecrawlSearchApi
import com.example.data.remote.FirecrawlSearchRequestDto
import com.example.data.remote.FirecrawlSearchResponseDto
import com.example.model.ImageSearchResult
import com.example.model.NewsSearchResult
import com.example.model.SafeSearchLevel
import com.example.model.SearchBundle
import com.example.model.SearchCategory
import com.example.model.SearchErrorType
import com.example.model.VideoSearchResult
import com.example.model.WebSearchResult
import com.example.security.InputSanitizer
import com.example.security.RateLimitDecision
import com.example.security.RateLimiter
import com.example.security.SanitizedQueryResult
import kotlinx.coroutines.CancellationException
import retrofit2.Response
import java.io.IOException
import java.net.SocketTimeoutException

private const val TAG = "FirecrawlSearchRepo"

sealed interface SearchOutcome {
    data class Success(val bundle: SearchBundle) : SearchOutcome
    data class Failure(
        val type: SearchErrorType,
        val message: String,
        val sanitizedQuery: String = "",
    ) : SearchOutcome
}

interface SearchRepository {
    suspend fun search(
        rawQuery: String,
        category: SearchCategory,
        safeSearch: SafeSearchLevel,
    ): SearchOutcome
}

class FirecrawlSearchRepository(
    private val api: FirecrawlSearchApi = FirecrawlNetworkClient.createApi(),
    private val rateLimiter: RateLimiter = RateLimiter(maxRequestsPerWindow = 10, windowMs = 60_000L, minIntervalMs = 800L),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : SearchRepository {

    override suspend fun search(
        rawQuery: String,
        category: SearchCategory,
        safeSearch: SafeSearchLevel,
    ): SearchOutcome {
        val sanitized = when (val result = InputSanitizer.sanitizeQuery(rawQuery)) {
            is SanitizedQueryResult.Invalid -> {
                return SearchOutcome.Failure(
                    type = SearchErrorType.INVALID_INPUT,
                    message = result.reason,
                )
            }
            is SanitizedQueryResult.Valid -> result.query
        }

        when (val decision = rateLimiter.tryAcquire()) {
            is RateLimitDecision.Blocked -> {
                return SearchOutcome.Failure(
                    type = SearchErrorType.RATE_LIMITED,
                    message = decision.reason,
                    sanitizedQuery = sanitized,
                )
            }
            RateLimitDecision.Allowed -> Unit
        }

        val effectiveQuery = when (category) {
            SearchCategory.VIDEOS -> "$sanitized video"
            else -> sanitized
        }

        val sources = when (category) {
            SearchCategory.ALL, SearchCategory.VIDEOS -> listOf("web")
            SearchCategory.IMAGES -> listOf("images")
            SearchCategory.NEWS -> listOf("news")
        }

        val startMs = clockMs()
        return try {
            val response = api.search(
                FirecrawlSearchRequestDto(
                    query = effectiveQuery,
                    limit = 10,
                    sources = sources,
                ),
            )
            handleResponse(response, sanitized, category, startMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            Log.e(TAG, "Firecrawl search request timed out", e)
            SearchOutcome.Failure(
                type = SearchErrorType.NETWORK,
                message = "Search timed out. Check your connection and try again.",
                sanitizedQuery = sanitized,
            )
        } catch (e: IOException) {
            Log.e(TAG, "Network error during Firecrawl search", e)
            SearchOutcome.Failure(
                type = SearchErrorType.NETWORK,
                message = "Network error while contacting Firecrawl Search. Please verify internet access.",
                sanitizedQuery = sanitized,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected Firecrawl search error", e)
            SearchOutcome.Failure(
                type = SearchErrorType.SERVER,
                message = "Search failed unexpectedly. Please try again.",
                sanitizedQuery = sanitized,
            )
        }
    }

    private suspend fun handleResponse(
        response: Response<FirecrawlSearchResponseDto>,
        sanitizedQuery: String,
        category: SearchCategory,
        startMs: Long,
    ): SearchOutcome {
        if (response.isSuccessful) {
            val body = response.body()
            if (body == null || (!body.success && body.data == null)) {
                val err = InputSanitizer.sanitizeDisplayText(body?.error)
                    .ifBlank { "Search returned an empty response." }
                return SearchOutcome.Failure(
                    type = SearchErrorType.SERVER,
                    message = err,
                    sanitizedQuery = sanitizedQuery,
                )
            }

            val data = body.data
            val elapsedMs = (clockMs() - startMs).coerceAtLeast(1L)

            val bundle = when (category) {
                SearchCategory.ALL -> {
                    val items = data?.web.orEmpty().mapNotNull { item ->
                        val cleanUrl = InputSanitizer.sanitizeWebUrl(item.url) ?: return@mapNotNull null
                        val domain = InputSanitizer.extractDomain(cleanUrl)
                        val title = InputSanitizer.sanitizeDisplayText(item.title ?: item.metadata?.title)
                            .ifBlank { domain }
                        val desc = InputSanitizer.sanitizeDisplayText(item.description ?: item.metadata?.description)
                        val favicon = InputSanitizer.sanitizeHttpsImageUrl(item.metadata?.favicon)
                        WebSearchResult(
                            title = title,
                            url = cleanUrl,
                            domain = domain,
                            description = desc,
                            faviconUrl = favicon,
                        )
                    }
                    SearchBundle(
                        query = sanitizedQuery,
                        category = SearchCategory.ALL,
                        webResults = items,
                        elapsedMs = elapsedMs,
                    )
                }

                SearchCategory.IMAGES -> {
                    val items = data?.images.orEmpty().mapNotNull { item ->
                        val imageUrl = InputSanitizer.sanitizeHttpsImageUrl(item.imageUrl ?: item.url)
                            ?: return@mapNotNull null
                        val pageUrl = InputSanitizer.sanitizeWebUrl(item.sourceUrl ?: item.url) ?: imageUrl
                        val domain = InputSanitizer.extractDomain(pageUrl)
                        val title = InputSanitizer.sanitizeDisplayText(item.title).ifBlank { domain }
                        ImageSearchResult(
                            title = title,
                            pageUrl = pageUrl,
                            imageUrl = imageUrl,
                            thumbnailUrl = imageUrl,
                            domain = domain,
                            width = item.imageWidth ?: item.width,
                            height = item.imageHeight ?: item.height,
                        )
                    }
                    SearchBundle(
                        query = sanitizedQuery,
                        category = SearchCategory.IMAGES,
                        imageResults = items,
                        elapsedMs = elapsedMs,
                    )
                }

                SearchCategory.VIDEOS -> {
                    val items = data?.web.orEmpty().mapNotNull { item ->
                        val cleanUrl = InputSanitizer.sanitizeWebUrl(item.url) ?: return@mapNotNull null
                        val domain = InputSanitizer.extractDomain(cleanUrl)
                        val title = InputSanitizer.sanitizeDisplayText(item.title ?: item.metadata?.title)
                            .ifBlank { domain }
                        val desc = InputSanitizer.sanitizeDisplayText(item.description ?: item.metadata?.description)
                        VideoSearchResult(
                            title = title,
                            url = cleanUrl,
                            domain = domain,
                            description = desc,
                            thumbnailUrl = InputSanitizer.sanitizeHttpsImageUrl(item.metadata?.ogImage),
                            publisher = domain,
                        )
                    }
                    SearchBundle(
                        query = sanitizedQuery,
                        category = SearchCategory.VIDEOS,
                        videoResults = items,
                        elapsedMs = elapsedMs,
                    )
                }

                SearchCategory.NEWS -> {
                    val items = data?.news.orEmpty().mapNotNull { item ->
                        val cleanUrl = InputSanitizer.sanitizeWebUrl(item.url) ?: return@mapNotNull null
                        val domain = InputSanitizer.sanitizeDisplayText(item.source)
                            .ifBlank { InputSanitizer.extractDomain(cleanUrl) }
                        val title = InputSanitizer.sanitizeDisplayText(item.title).ifBlank { domain }
                        val desc = InputSanitizer.sanitizeDisplayText(item.snippet ?: item.description)
                        NewsSearchResult(
                            title = title,
                            url = cleanUrl,
                            domain = domain,
                            description = desc,
                            faviconUrl = null,
                            thumbnailUrl = InputSanitizer.sanitizeHttpsImageUrl(item.imageUrl),
                            age = InputSanitizer.sanitizeDisplayText(item.date).ifBlank { null },
                        )
                    }
                    SearchBundle(
                        query = sanitizedQuery,
                        category = SearchCategory.NEWS,
                        newsResults = items,
                        elapsedMs = elapsedMs,
                    )
                }
            }

            return SearchOutcome.Success(bundle)
        }

        return when (response.code()) {
            429, 402 -> {
                val retryAfter = response.headers()["Retry-After"]?.toLongOrNull()
                rateLimiter.recordServerRateLimit(retryAfter)
                SearchOutcome.Failure(
                    type = SearchErrorType.RATE_LIMITED,
                    message = "Firecrawl keyless rate limit reached (HTTP ${response.code()}). Please wait ${retryAfter ?: 15}s and try again.",
                    sanitizedQuery = sanitizedQuery,
                )
            }
            400, 422 -> SearchOutcome.Failure(
                type = SearchErrorType.INVALID_INPUT,
                message = "Search query could not be processed (HTTP ${response.code()}).",
                sanitizedQuery = sanitizedQuery,
            )
            in 500..599 -> SearchOutcome.Failure(
                type = SearchErrorType.SERVER,
                message = "Firecrawl Search service is temporarily unavailable (HTTP ${response.code()}).",
                sanitizedQuery = sanitizedQuery,
            )
            else -> SearchOutcome.Failure(
                type = SearchErrorType.SERVER,
                message = "Search request failed (HTTP ${response.code()}).",
                sanitizedQuery = sanitizedQuery,
            )
        }
    }
}
