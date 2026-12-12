package com.example.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.AiRepository
import com.example.data.repository.CitationExtractor
import com.example.data.repository.DataStorePrivacyPreferencesRepository
import com.example.data.repository.FirebaseAiRepository
import com.example.data.repository.FirecrawlSearchRepository
import com.example.data.repository.PrivacyPreferences
import com.example.data.repository.PrivacyPreferencesRepository
import com.example.data.repository.SearchOutcome
import com.example.data.repository.SearchRepository
import com.example.model.AiMessage
import com.example.model.AiUiState
import com.example.model.SafeSearchLevel
import com.example.model.SearchBundle
import com.example.model.SearchCategory
import com.example.model.SearchUiState
import com.example.security.InputSanitizer
import com.example.security.RateLimitDecision
import com.example.security.RateLimiter
import com.example.security.SanitizedQueryResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "SearchViewModel"

class SearchViewModel(
    private val searchRepository: SearchRepository,
    private val aiRepository: AiRepository,
    private val privacyRepository: PrivacyPreferencesRepository,
    private val aiRateLimiter: RateLimiter = RateLimiter(maxRequestsPerWindow = 15, windowMs = 60_000L, minIntervalMs = 600L),
) : ViewModel() {

    private val _queryInput = MutableStateFlow("")
    val queryInput: StateFlow<String> = _queryInput.asStateFlow()

    private val _selectedCategory = MutableStateFlow(SearchCategory.ALL)
    val selectedCategory: StateFlow<SearchCategory> = _selectedCategory.asStateFlow()

    private val _searchUiState = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val searchUiState: StateFlow<SearchUiState> = _searchUiState.asStateFlow()

    private val _aiUiState = MutableStateFlow<AiUiState>(AiUiState.Idle)
    val aiUiState: StateFlow<AiUiState> = _aiUiState.asStateFlow()

    private val _followUpInput = MutableStateFlow("")
    val followUpInput: StateFlow<String> = _followUpInput.asStateFlow()

    private val _showPrivacySheet = MutableStateFlow(false)
    val showPrivacySheet: StateFlow<Boolean> = _showPrivacySheet.asStateFlow()

    val privacyPreferences: StateFlow<PrivacyPreferences> = privacyRepository.preferences
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = PrivacyPreferences(),
        )

    private var activeSearchJob: Job? = null
    private var activeFollowUpJob: Job? = null
    private var currentBundle: SearchBundle? = null

    fun onQueryInputChange(value: String) {
        _queryInput.value = value.take(InputSanitizer.MAX_QUERY_LENGTH + 20)
    }

    fun clearQueryInput() {
        _queryInput.value = ""
    }

    fun returnToHome() {
        activeSearchJob?.cancel()
        activeFollowUpJob?.cancel()
        currentBundle = null
        _queryInput.value = ""
        _followUpInput.value = ""
        _searchUiState.value = SearchUiState.Idle
        _aiUiState.value = AiUiState.Idle
    }

    fun onCategorySelected(category: SearchCategory) {
        if (_selectedCategory.value == category) return
        _selectedCategory.value = category
        val activeQuery = _queryInput.value.trim()
        if (activeQuery.isNotEmpty() && _searchUiState.value !is SearchUiState.Idle) {
            submitSearch(rawQuery = activeQuery, categoryOverride = category)
        }
    }

    fun submitSearch(
        rawQuery: String = _queryInput.value,
        categoryOverride: SearchCategory? = null,
    ) {
        val category = categoryOverride ?: _selectedCategory.value
        _selectedCategory.value = category

        val sanitized = when (val result = InputSanitizer.sanitizeQuery(rawQuery)) {
            is SanitizedQueryResult.Invalid -> {
                _searchUiState.value = SearchUiState.Error(
                    type = com.example.model.SearchErrorType.INVALID_INPUT,
                    message = result.reason,
                )
                return
            }
            is SanitizedQueryResult.Valid -> result.query
        }

        _queryInput.value = sanitized
        activeSearchJob?.cancel()
        activeFollowUpJob?.cancel()

        activeSearchJob = viewModelScope.launch {
            _searchUiState.value = SearchUiState.Loading(query = sanitized, category = category)
            _aiUiState.value = AiUiState.Loading

            try {
                val safeSearch = privacyPreferences.value.safeSearchLevel
                when (val outcome = searchRepository.search(sanitized, category, safeSearch)) {
                    is SearchOutcome.Success -> {
                        currentBundle = outcome.bundle
                        _searchUiState.value = SearchUiState.Success(outcome.bundle)
                        privacyRepository.recordQueryIfConsented(sanitized)

                        val previewCitations = CitationExtractor.extract(outcome.bundle)
                        try {
                            val summary = aiRepository.synthesizeSearchAnswer(
                                query = sanitized,
                                bundle = outcome.bundle,
                                onPartial = { partial ->
                                    if (partial.isNotBlank()) {
                                        _aiUiState.value = AiUiState.Streaming(
                                            text = partial,
                                            citations = previewCitations,
                                        )
                                    }
                                },
                            )
                            _aiUiState.value = AiUiState.Ready(messages = listOf(summary))
                        } catch (e: TimeoutCancellationException) {
                            Log.e(TAG, "Gemini synthesis timed out", e)
                            _aiUiState.value = AiUiState.Error(
                                "AI synthesis timed out. Search results above are ready to browse.",
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.e(TAG, "Gemini synthesis failed", e)
                            _aiUiState.value = AiUiState.Error(
                                e.localizedMessage ?: "AI synthesis failed. Please try again.",
                            )
                        }
                    }
                    is SearchOutcome.Failure -> {
                        currentBundle = null
                        _searchUiState.value = SearchUiState.Error(
                            type = outcome.type,
                            message = outcome.message,
                            query = sanitized,
                        )
                        _aiUiState.value = AiUiState.Idle
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Search failed unexpectedly", e)
                currentBundle = null
                _searchUiState.value = SearchUiState.Error(
                    type = com.example.model.SearchErrorType.SERVER,
                    message = e.localizedMessage ?: "Search failed unexpectedly.",
                    query = sanitized,
                )
                _aiUiState.value = AiUiState.Error("Unable to synthesize AI overview because search failed.")
            }
        }
    }

    fun onFollowUpInputChange(value: String) {
        _followUpInput.value = value.take(InputSanitizer.MAX_QUERY_LENGTH + 20)
    }

    fun submitFollowUp() {
        val bundle = currentBundle ?: return
        val currentReady = _aiUiState.value as? AiUiState.Ready ?: return

        val sanitized = when (val result = InputSanitizer.sanitizeQuery(_followUpInput.value)) {
            is SanitizedQueryResult.Invalid -> {
                _aiUiState.value = currentReady.copy(errorMessage = result.reason)
                return
            }
            is SanitizedQueryResult.Valid -> result.query
        }

        activeFollowUpJob?.cancel()
        activeFollowUpJob = viewModelScope.launch {
            when (val decision = aiRateLimiter.tryAcquire()) {
                is RateLimitDecision.Blocked -> {
                    _aiUiState.value = currentReady.copy(errorMessage = decision.reason)
                    return@launch
                }
                RateLimitDecision.Allowed -> Unit
            }

            val userMsg = AiMessage(
                id = UUID.randomUUID().toString(),
                isUser = true,
                text = sanitized,
                isPlaceholder = false,
            )
            val updatedHistory = currentReady.messages + userMsg
            _followUpInput.value = ""
            _aiUiState.value = currentReady.copy(
                messages = updatedHistory,
                isReplying = true,
                errorMessage = null,
            )

            try {
                val reply = aiRepository.answerFollowUp(
                    followUpPrompt = sanitized,
                    bundle = bundle,
                    history = updatedHistory,
                    onPartial = { partial ->
                        if (partial.isNotBlank()) {
                            _aiUiState.value = AiUiState.Ready(
                                messages = updatedHistory,
                                isReplying = true,
                                streamingReplyText = partial,
                                errorMessage = null,
                            )
                        }
                    },
                )
                _aiUiState.value = AiUiState.Ready(
                    messages = updatedHistory + reply,
                    isReplying = false,
                    streamingReplyText = "",
                    errorMessage = null,
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI follow-up timed out", e)
                _aiUiState.value = AiUiState.Ready(
                    messages = updatedHistory,
                    isReplying = false,
                    streamingReplyText = "",
                    errorMessage = "Follow-up timed out. Please try again.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI follow-up failed", e)
                _aiUiState.value = AiUiState.Ready(
                    messages = updatedHistory,
                    isReplying = false,
                    streamingReplyText = "",
                    errorMessage = e.localizedMessage ?: "Failed to answer follow-up question.",
                )
            }
        }
    }

    fun setHistoryConsent(granted: Boolean) {
        viewModelScope.launch {
            privacyRepository.setHistoryConsent(granted)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            privacyRepository.clearHistory()
        }
    }

    fun setSafeSearchLevel(level: SafeSearchLevel) {
        viewModelScope.launch {
            privacyRepository.setSafeSearchLevel(level)
        }
    }

    fun openPrivacySheet() {
        _showPrivacySheet.value = true
    }

    fun closePrivacySheet() {
        _showPrivacySheet.value = false
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val appContext = context.applicationContext
            return SearchViewModel(
                searchRepository = FirecrawlSearchRepository(),
                aiRepository = FirebaseAiRepository(),
                privacyRepository = DataStorePrivacyPreferencesRepository(appContext),
            ) as T
        }
    }
}
