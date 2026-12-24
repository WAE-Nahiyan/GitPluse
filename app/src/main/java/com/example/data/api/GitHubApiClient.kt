package com.example.data.api

import com.example.data.security.TokenRedactor
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.File
import java.util.concurrent.TimeUnit

object GitHubApiClient {
    const val BASE_URL = "https://api.github.com/"
    const val API_HOST = "api.github.com"

    fun createMoshi(): Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    /**
     * Parses RFC 8288 Link header to check if rel="next" exists.
     */
    fun hasNextPage(linkHeader: String?): Boolean {
        if (linkHeader.isNullOrBlank()) return false
        return linkHeader.split(",").any { part ->
            part.contains("rel=\"next\"") || part.contains("rel=next")
        }
    }

    /**
     * Builds the Retrofit API OkHttp client with:
     * - Authorization header ONLY for api.github.com
     * - GitHub REST API v3 headers
     * - Disk HTTP cache for ETag / conditional requests
     * - Redacted logging (never prints PAT or Authorization header)
     */
    fun createApiOkHttpClient(
        cacheDir: File?,
        tokenProvider: () -> String?,
        onRateLimitHeaders: ((remaining: Int, limit: Int, resetEpochSec: Long) -> Unit)? = null
    ): OkHttpClient {
        val authInterceptor = Interceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder()
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "GitDeck-Android/1.0")

            if (original.url.host.equals(API_HOST, ignoreCase = true)) {
                if (original.header("Authorization") == null) {
                    val token = tokenProvider()?.trim()
                    if (!token.isNullOrEmpty()) {
                        builder.header("Authorization", "Bearer $token")
                    }
                }
            } else {
                builder.removeHeader("Authorization")
            }

            val response = chain.proceed(builder.build())
            val remaining = response.header("X-RateLimit-Remaining")?.toIntOrNull()
            val limit = response.header("X-RateLimit-Limit")?.toIntOrNull()
            val reset = response.header("X-RateLimit-Reset")?.toLongOrNull()
            if (remaining != null && limit != null && reset != null) {
                onRateLimitHeaders?.invoke(remaining, limit, reset)
            }
            response
        }

        val logging = HttpLoggingInterceptor { message ->
            // Always redact any accidental token echo
            TokenRedactor.redact(message)
        }.apply {
            level = HttpLoggingInterceptor.Level.NONE
            redactHeader("Authorization")
        }

        val builder = OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .addInterceptor(logging)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)

        if (cacheDir != null) {
            val httpCacheDir = File(cacheDir, "github_http_cache")
            builder.cache(Cache(httpCacheDir, 12L * 1024L * 1024L))
        }

        return builder.build()
    }

    /**
     * Separate OkHttp client with followRedirects=false for manual redirect handling
     * when downloading artifact ZIPs or raw job logs so Authorization headers are NEVER
     * forwarded to signed S3 / blob storage hosts.
     */
    fun createRedirectSafeDownloadClient(): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun createService(
        okHttpClient: OkHttpClient,
        moshi: Moshi = createMoshi()
    ): GitHubApiService = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GitHubApiService::class.java)
}
