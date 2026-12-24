package com.example.data.api

import com.example.data.security.TokenRedactor
import com.squareup.moshi.Moshi
import okhttp3.ResponseBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class GitHubApiError(
    open val userMessage: String,
    open val httpCode: Int? = null
) {
    data class Unauthorized(
        override val userMessage: String = "Token rejected (401). Please update your GitHub PAT."
    ) : GitHubApiError(userMessage, 401)

    data class Forbidden(
        override val userMessage: String,
        val missingScopeHint: String = "Check PAT scopes: repo, workflow, delete_repo (classic) or Actions, Contents, Administration read+write + Metadata read (fine-grained)."
    ) : GitHubApiError(userMessage, 403)

    data class RateLimited(
        val remaining: Int,
        val resetEpochSeconds: Long,
        override val userMessage: String
    ) : GitHubApiError(userMessage, 403)

    data class NotFound(
        override val userMessage: String = "Resource not found (404). Pull to refresh the list."
    ) : GitHubApiError(userMessage, 404)

    data class ValidationError(
        override val userMessage: String
    ) : GitHubApiError(userMessage, 422)

    data class NetworkError(
        override val userMessage: String
    ) : GitHubApiError(userMessage, null)

    data class Unexpected(
        override val userMessage: String,
        override val httpCode: Int? = null
    ) : GitHubApiError(userMessage, httpCode)
}

object GitHubErrorMapper {
    private val moshi: Moshi = GitHubApiClient.createMoshi()
    private val errorAdapter = moshi.adapter(GitHubErrorBodyDto::class.java)

    fun mapHttpError(
        code: Int,
        errorBody: ResponseBody?,
        rateLimitRemaining: String? = null,
        rateLimitReset: String? = null
    ): GitHubApiError {
        val rawBody = runCatching { errorBody?.string() }.getOrNull()
        val parsedMsg = rawBody?.let {
            runCatching { errorAdapter.fromJson(it)?.message }.getOrNull()
        }
        val cleanMsg = TokenRedactor.redact(parsedMsg).takeIf { it.isNotBlank() }

        return when (code) {
            401 -> GitHubApiError.Unauthorized(
                cleanMsg?.let { "Authentication failed: $it" }
                    ?: "Token expired or invalid (401). Please sign in again."
            )

            403 -> {
                val remaining = rateLimitRemaining?.toIntOrNull()
                val resetSec = rateLimitReset?.toLongOrNull() ?: 0L
                val isRateLimit = remaining == 0 || (cleanMsg?.contains("rate limit", ignoreCase = true) == true)
                if (isRateLimit) {
                    val resetStr = formatResetTime(resetSec)
                    GitHubApiError.RateLimited(
                        remaining = remaining ?: 0,
                        resetEpochSeconds = resetSec,
                        userMessage = "GitHub rate limit reached (0 left). Resets at $resetStr."
                    )
                } else {
                    GitHubApiError.Forbidden(
                        userMessage = cleanMsg?.let { "Access denied (403): $it" }
                            ?: "Access denied (403). Token may be missing required permissions."
                    )
                }
            }

            404 -> GitHubApiError.NotFound(
                cleanMsg?.let { "Not found (404): $it" }
                    ?: "Repository, run, or artifact not found (404). Try refreshing."
            )

            422 -> GitHubApiError.ValidationError(
                cleanMsg?.let { "Validation failed (422): $it" }
                    ?: "GitHub rejected the request (422). Verify input fields."
            )

            else -> GitHubApiError.Unexpected(
                userMessage = cleanMsg?.let { "GitHub API error ($code): $it" }
                    ?: "Unexpected GitHub error ($code).",
                httpCode = code
            )
        }
    }

    fun mapThrowable(t: Throwable): GitHubApiError {
        val redacted = TokenRedactor.redact(t.message)
        return when (t) {
            is UnknownHostException -> GitHubApiError.NetworkError("No internet connection. Check your network and retry.")
            is SocketTimeoutException -> GitHubApiError.NetworkError("Connection timed out while contacting GitHub.")
            is IOException -> GitHubApiError.NetworkError(
                if (redacted.isNotBlank()) "Network error: $redacted" else "Network error communicating with GitHub."
            )
            else -> GitHubApiError.Unexpected(
                if (redacted.isNotBlank()) redacted else "An unexpected error occurred."
            )
        }
    }

    fun formatResetTime(epochSeconds: Long): String {
        if (epochSeconds <= 0L) return "soon"
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        return sdf.format(Date(epochSeconds * 1000L))
    }
}
