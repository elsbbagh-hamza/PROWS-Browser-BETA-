package com.example.data.remote

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.ConnectionSpec
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

object FirecrawlNetworkClient {
    const val BASE_URL = "https://api.firecrawl.dev/"

    fun createApi(
        baseUrl: String = BASE_URL,
    ): FirecrawlSearchApi {
        // Keyless Firecrawl requests must NOT send an Authorization header.
        val tlsEnforcementInterceptor = Interceptor { chain ->
            val original = chain.request()
            if (!original.url.isHttps && !baseUrl.startsWith("http://localhost") && !baseUrl.startsWith("http://127.0.0.1")) {
                throw IOException("Blocked non-HTTPS request to ${original.url.host}")
            }
            val request = original.newBuilder()
                .removeHeader("Authorization")
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .build()
            chain.proceed(request)
        }

        val okHttpClient = OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
            .addInterceptor(tlsEnforcementInterceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(FirecrawlSearchApi::class.java)
    }
}
