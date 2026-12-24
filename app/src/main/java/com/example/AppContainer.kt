package com.example

import android.content.Context
import com.example.data.api.GitHubApiClient
import com.example.data.download.ArtifactDownloader
import com.example.data.local.GitDeckDatabase
import com.example.data.repository.GitHubRepository
import com.example.data.security.SecureTokenStore
import com.example.data.security.TokenStorage

/**
 * Simple manual dependency container for GitDeck.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val tokenStorage: TokenStorage = SecureTokenStore(appContext)
    val database: GitDeckDatabase = GitDeckDatabase.getInstance(appContext)

    private var repoRef: GitHubRepository? = null

    private val okHttpClient = GitHubApiClient.createApiOkHttpClient(
        cacheDir = appContext.cacheDir,
        tokenProvider = { tokenStorage.getToken() },
        onRateLimitHeaders = { remaining, limit, reset ->
            repoRef?.updateRateLimitFromHeaders(remaining, limit, reset)
        }
    )

    private val apiService = GitHubApiClient.createService(okHttpClient)
    private val sharedDownloadClient = GitHubApiClient.createRedirectSafeDownloadClient()

    val repository: GitHubRepository = GitHubRepository(
        api = apiService,
        cacheDao = database.cacheDao(),
        tokenStorage = tokenStorage,
        downloadClient = sharedDownloadClient
    ).also { repoRef = it }

    val artifactDownloader: ArtifactDownloader = ArtifactDownloader(
        context = appContext,
        downloadClient = sharedDownloadClient,
        tokenProvider = { tokenStorage.getToken() }
    )
}
