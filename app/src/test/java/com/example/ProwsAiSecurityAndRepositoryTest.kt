package com.example

import com.example.data.remote.FirecrawlImageResultDto
import com.example.data.remote.FirecrawlMetadataDto
import com.example.data.remote.FirecrawlNewsResultDto
import com.example.data.remote.FirecrawlSearchApi
import com.example.data.remote.FirecrawlSearchDataDto
import com.example.data.remote.FirecrawlSearchRequestDto
import com.example.data.remote.FirecrawlSearchResponseDto
import com.example.data.remote.FirecrawlWebResultDto
import com.example.data.repository.FirecrawlSearchRepository
import com.example.data.repository.PlaceholderAiRepository
import com.example.data.repository.PrivacyPreferences
import com.example.data.repository.PrivacyPreferencesRepository
import com.example.data.repository.SearchOutcome
import com.example.model.AiUiState
import com.example.model.SafeSearchLevel
import com.example.model.SearchCategory
import com.example.model.SearchErrorType
import com.example.model.SearchUiState
import com.example.security.InputSanitizer
import com.example.security.RateLimitDecision
import com.example.security.RateLimiter
import com.example.security.SanitizedQueryResult
import com.example.viewmodel.SearchViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class ProwsAiSecurityAndRepositoryTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `input sanitizer strips html control chars and unsafe url schemes`() {
        val sanitized = InputSanitizer.sanitizeQuery("  <b>kotlin</b>\u0000  javascript:alert(1)   coroutines  ")
        assertTrue(sanitized is SanitizedQueryResult.Valid)
        assertEquals("kotlin alert(1) coroutines", (sanitized as SanitizedQueryResult.Valid).query)

        assertTrue(InputSanitizer.sanitizeQuery("   <script></script>   ") is SanitizedQueryResult.Invalid)

        assertNull(InputSanitizer.sanitizeWebUrl("javascript:alert(1)"))
        assertNull(InputSanitizer.sanitizeWebUrl("file:///etc/passwd"))
        assertNull(InputSanitizer.sanitizeHttpsImageUrl("http://example.com/icon.png"))
        assertEquals("https://example.com/icon.png", InputSanitizer.sanitizeHttpsImageUrl("https://example.com/icon.png"))
    }

    @Test
    fun `rate limiter enforces cooldown and sliding window`() = runTest {
        var nowMs = 1_000L
        val limiter = RateLimiter(
            maxRequestsPerWindow = 2,
            windowMs = 10_000L,
            minIntervalMs = 500L,
            clockMs = { nowMs },
        )

        assertEquals(RateLimitDecision.Allowed, limiter.tryAcquire())
        nowMs += 100L
        assertTrue(limiter.tryAcquire() is RateLimitDecision.Blocked)

        nowMs += 500L
        assertEquals(RateLimitDecision.Allowed, limiter.tryAcquire())

        nowMs += 600L
        assertTrue(limiter.tryAcquire() is RateLimitDecision.Blocked)

        nowMs += 10_000L
        assertEquals(RateLimitDecision.Allowed, limiter.tryAcquire())
    }

    @Test
    fun `firecrawl repository queries keyless sources and filters unsafe urls`() = runTest {
        var clock = 1_000L
        val fakeApi = FakeFirecrawlSearchApi()
        val repo = FirecrawlSearchRepository(
            api = fakeApi,
            rateLimiter = RateLimiter(clockMs = { clock }),
            clockMs = { clock },
        )

        val webOutcome = repo.search("<b>android</b> compose", SearchCategory.ALL, SafeSearchLevel.MODERATE)
        assertTrue(webOutcome is SearchOutcome.Success)
        val webBundle = (webOutcome as SearchOutcome.Success).bundle
        assertEquals("android compose", webBundle.query)
        assertEquals(listOf("web"), fakeApi.lastRequest?.sources)
        assertEquals(1, webBundle.webResults.size)
        assertEquals("Jetpack Compose Official", webBundle.webResults.first().title)
        assertEquals("https://developer.android.com/compose", webBundle.webResults.first().url)

        clock += 2_000L
        val imageOutcome = repo.search("android logo", SearchCategory.IMAGES, SafeSearchLevel.MODERATE)
        assertTrue(imageOutcome is SearchOutcome.Success)
        assertEquals(listOf("images"), fakeApi.lastRequest?.sources)
        assertEquals(1, (imageOutcome as SearchOutcome.Success).bundle.imageResults.size)

        clock += 2_000L
        val videoOutcome = repo.search("compose tutorial", SearchCategory.VIDEOS, SafeSearchLevel.MODERATE)
        assertTrue(videoOutcome is SearchOutcome.Success)
        assertEquals("compose tutorial video", fakeApi.lastRequest?.query)
        assertEquals(1, (videoOutcome as SearchOutcome.Success).bundle.videoResults.size)

        clock += 2_000L
        val newsOutcome = repo.search("android release", SearchCategory.NEWS, SafeSearchLevel.MODERATE)
        assertTrue(newsOutcome is SearchOutcome.Success)
        assertEquals(listOf("news"), fakeApi.lastRequest?.sources)
        assertEquals(1, (newsOutcome as SearchOutcome.Success).bundle.newsResults.size)
    }

    @Test
    fun `firecrawl repository handles HTTP 429 rate limits properly`() = runTest {
        val clock = 1_000L
        val errorApi = FakeFirecrawlSearchApi(errorCode = 429)
        val repo = FirecrawlSearchRepository(
            api = errorApi,
            rateLimiter = RateLimiter(clockMs = { clock }),
            clockMs = { clock },
        )

        val rateLimited = repo.search("kotlin", SearchCategory.ALL, SafeSearchLevel.MODERATE)
        assertTrue(rateLimited is SearchOutcome.Failure)
        assertEquals(SearchErrorType.RATE_LIMITED, (rateLimited as SearchOutcome.Failure).type)
    }

    @Test
    fun `ai assistant cites actual firecrawl search results and enforces search history consent`() = runTest {
        var nowMs = 10_000L
        val privacyRepo = InMemoryPrivacyRepository()
        val viewModel = SearchViewModel(
            searchRepository = FirecrawlSearchRepository(
                api = FakeFirecrawlSearchApi(),
                rateLimiter = RateLimiter(clockMs = { nowMs }),
                clockMs = { nowMs },
            ),
            aiRepository = PlaceholderAiRepository(),
            privacyRepository = privacyRepo,
            aiRateLimiter = RateLimiter(clockMs = { nowMs }),
        )

        viewModel.submitSearch("jetpack compose")
        advanceUntilIdle()

        val searchState = viewModel.searchUiState.value
        assertTrue(searchState is SearchUiState.Success)
        val aiState = viewModel.aiUiState.value
        assertTrue(aiState is AiUiState.Ready)
        val firstMessage = (aiState as AiUiState.Ready).messages.first()
        assertTrue(firstMessage.isPlaceholder)
        assertEquals(1, firstMessage.citations.size)
        assertEquals("https://developer.android.com/compose", firstMessage.citations.first().url)
        assertTrue(privacyRepo.currentPrefs().searchHistory.isEmpty())

        nowMs += 2_000L
        viewModel.setHistoryConsent(true)
        advanceUntilIdle()
        viewModel.submitSearch("kotlin coroutines")
        advanceUntilIdle()
        assertEquals(listOf("kotlin coroutines"), privacyRepo.currentPrefs().searchHistory)

        nowMs += 2_000L
        viewModel.onFollowUpInputChange("compose documentation")
        viewModel.submitFollowUp()
        advanceUntilIdle()
        val readyAfterFollowUp = viewModel.aiUiState.value as AiUiState.Ready
        assertEquals(3, readyAfterFollowUp.messages.size)
        assertFalse(readyAfterFollowUp.messages[2].citations.isEmpty())

        viewModel.setHistoryConsent(false)
        advanceUntilIdle()
        assertTrue(privacyRepo.currentPrefs().searchHistory.isEmpty())
    }
}

private class InMemoryPrivacyRepository : PrivacyPreferencesRepository {
    private val state = MutableStateFlow(PrivacyPreferences())
    override val preferences: Flow<PrivacyPreferences> = state

    fun currentPrefs(): PrivacyPreferences = state.value

    override suspend fun setHistoryConsent(granted: Boolean) {
        state.value = if (granted) {
            state.value.copy(historyConsentGranted = true)
        } else {
            state.value.copy(historyConsentGranted = false, searchHistory = emptyList())
        }
    }

    override suspend fun setSafeSearchLevel(level: SafeSearchLevel) {
        state.value = state.value.copy(safeSearchLevel = level)
    }

    override suspend fun recordQueryIfConsented(sanitizedQuery: String) {
        if (!state.value.historyConsentGranted) return
        val updated = listOf(sanitizedQuery) + state.value.searchHistory.filterNot { it == sanitizedQuery }
        state.value = state.value.copy(searchHistory = updated)
    }

    override suspend fun clearHistory() {
        state.value = state.value.copy(searchHistory = emptyList())
    }
}

private class FakeFirecrawlSearchApi(
    private val errorCode: Int? = null,
) : FirecrawlSearchApi {

    var lastRequest: FirecrawlSearchRequestDto? = null

    override suspend fun search(
        request: FirecrawlSearchRequestDto,
    ): Response<FirecrawlSearchResponseDto> {
        lastRequest = request
        if (errorCode != null) {
            return Response.error(errorCode, "error".toResponseBody("application/json".toMediaType()))
        }

        val source = request.sources.firstOrNull() ?: "web"
        val data = when (source) {
            "images" -> FirecrawlSearchDataDto(
                images = listOf(
                    FirecrawlImageResultDto(
                        title = "Android Mascot",
                        url = "https://developer.android.com/full.png",
                        imageUrl = "https://developer.android.com/full.png",
                        sourceUrl = "https://developer.android.com",
                        imageWidth = 800,
                        imageHeight = 600,
                    ),
                ),
            )
            "news" -> FirecrawlSearchDataDto(
                news = listOf(
                    FirecrawlNewsResultDto(
                        title = "Android SDK Update Released",
                        url = "https://android-developers.googleblog.com/update",
                        snippet = "New release brings performance improvements.",
                        date = "3 hours ago",
                        source = "Android Developers Blog",
                        imageUrl = "https://blogger.googleusercontent.com/img.jpg",
                    ),
                ),
            )
            else -> FirecrawlSearchDataDto(
                web = listOf(
                    FirecrawlWebResultDto(
                        title = "<b>Jetpack Compose</b> Official",
                        url = "https://developer.android.com/compose",
                        description = "Modern toolkit for building native Android UI.",
                        position = 1,
                        metadata = FirecrawlMetadataDto(
                            favicon = "https://developer.android.com/favicon.ico",
                            ogImage = "https://developer.android.com/og.png",
                        ),
                    ),
                    FirecrawlWebResultDto(
                        title = "Malicious Link",
                        url = "javascript:alert(1)",
                        description = "Should be dropped.",
                        position = 2,
                    ),
                ),
            )
        }

        return Response.success(
            FirecrawlSearchResponseDto(
                success = true,
                data = data,
            ),
        )
    }
}
