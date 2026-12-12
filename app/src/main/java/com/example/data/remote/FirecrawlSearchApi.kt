package com.example.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.POST

interface FirecrawlSearchApi {
    @POST("v2/search")
    suspend fun search(
        @Body request: FirecrawlSearchRequestDto,
    ): Response<FirecrawlSearchResponseDto>
}
