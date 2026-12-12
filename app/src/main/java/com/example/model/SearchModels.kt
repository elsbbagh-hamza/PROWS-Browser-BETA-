package com.example.model

enum class SearchCategory(val label: String) {
    ALL("All"),
    IMAGES("Images"),
    VIDEOS("Videos"),
    NEWS("News"),
}

enum class SafeSearchLevel(val label: String) {
    MODERATE("Moderate"),
    STRICT("Strict"),
    OFF("Off"),
}

data class WebSearchResult(
    val title: String,
    val url: String,
    val domain: String,
    val description: String,
    val faviconUrl: String?,
    val age: String? = null,
)

data class ImageSearchResult(
    val title: String,
    val pageUrl: String,
    val imageUrl: String,
    val thumbnailUrl: String,
    val domain: String,
    val width: Int? = null,
    val height: Int? = null,
)

data class VideoSearchResult(
    val title: String,
    val url: String,
    val domain: String,
    val description: String,
    val thumbnailUrl: String?,
    val duration: String? = null,
    val publisher: String? = null,
    val age: String? = null,
)

data class NewsSearchResult(
    val title: String,
    val url: String,
    val domain: String,
    val description: String,
    val faviconUrl: String?,
    val thumbnailUrl: String?,
    val age: String? = null,
)

data class SearchBundle(
    val query: String,
    val category: SearchCategory,
    val webResults: List<WebSearchResult> = emptyList(),
    val imageResults: List<ImageSearchResult> = emptyList(),
    val videoResults: List<VideoSearchResult> = emptyList(),
    val newsResults: List<NewsSearchResult> = emptyList(),
    val elapsedMs: Long = 0L,
) {
    val isEmpty: Boolean
        get() = when (category) {
            SearchCategory.ALL -> webResults.isEmpty()
            SearchCategory.IMAGES -> imageResults.isEmpty()
            SearchCategory.VIDEOS -> videoResults.isEmpty()
            SearchCategory.NEWS -> newsResults.isEmpty()
        }
}

data class Citation(
    val index: Int,
    val title: String,
    val url: String,
    val domain: String,
    val snippet: String,
)

data class AiMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val citations: List<Citation> = emptyList(),
    val isPlaceholder: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis(),
)

enum class SearchErrorType {
    INVALID_INPUT,
    RATE_LIMITED,
    NETWORK,
    SERVER,
}

sealed interface SearchUiState {
    data object Idle : SearchUiState
    data class Loading(val query: String, val category: SearchCategory) : SearchUiState
    data class Success(val bundle: SearchBundle) : SearchUiState
    data class Error(
        val type: SearchErrorType,
        val message: String,
        val query: String = "",
    ) : SearchUiState
}

sealed interface AiUiState {
    data object Idle : AiUiState
    data object Loading : AiUiState
    data class Streaming(
        val text: String,
        val citations: List<Citation>,
    ) : AiUiState
    data class Ready(
        val messages: List<AiMessage>,
        val isReplying: Boolean = false,
        val streamingReplyText: String = "",
        val errorMessage: String? = null,
    ) : AiUiState
    data class Error(val message: String) : AiUiState
}
