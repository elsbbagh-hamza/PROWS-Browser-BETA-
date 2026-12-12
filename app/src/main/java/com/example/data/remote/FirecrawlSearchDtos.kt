package com.example.data.remote

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class FirecrawlSearchRequestDto(
    val query: String,
    val limit: Int = 10,
    val sources: List<String> = listOf("web"),
)

@JsonClass(generateAdapter = true)
data class FirecrawlSearchResponseDto(
    val success: Boolean = false,
    val data: FirecrawlSearchDataDto? = null,
    val warning: String? = null,
    val error: String? = null,
    val id: String? = null,
)

@JsonClass(generateAdapter = true)
data class FirecrawlSearchDataDto(
    val web: List<FirecrawlWebResultDto> = emptyList(),
    val images: List<FirecrawlImageResultDto> = emptyList(),
    val news: List<FirecrawlNewsResultDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class FirecrawlWebResultDto(
    val url: String? = null,
    val title: String? = null,
    val description: String? = null,
    val position: Int? = null,
    val metadata: FirecrawlMetadataDto? = null,
)

@JsonClass(generateAdapter = true)
data class FirecrawlMetadataDto(
    val title: String? = null,
    val description: String? = null,
    val favicon: String? = null,
    val ogImage: String? = null,
)

@JsonClass(generateAdapter = true)
data class FirecrawlImageResultDto(
    val url: String? = null,
    val title: String? = null,
    val imageUrl: String? = null,
    val sourceUrl: String? = null,
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val width: Int? = null,
    val height: Int? = null,
    val position: Int? = null,
)

@JsonClass(generateAdapter = true)
data class FirecrawlNewsResultDto(
    val url: String? = null,
    val title: String? = null,
    val snippet: String? = null,
    val description: String? = null,
    val date: String? = null,
    val source: String? = null,
    val imageUrl: String? = null,
    val position: Int? = null,
)
