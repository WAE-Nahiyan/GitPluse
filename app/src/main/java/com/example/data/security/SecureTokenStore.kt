package com.example.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface TokenStorage {
    val tokenFlow: StateFlow<String?>
    fun getToken(): String?
    fun saveToken(token: String)
    fun clearToken()
    fun getDefaultRepo(): String?
    fun setDefaultRepo(repoFullName: String?)
    fun getRefreshIntervalSeconds(): Int
    fun setRefreshIntervalSeconds(seconds: Int)
    fun isAutoRefreshEnabled(): Boolean
    fun setAutoRefreshEnabled(enabled: Boolean)
    fun isOfflineCacheEnabled(): Boolean
    fun setOfflineCacheEnabled(enabled: Boolean)
}

/**
 * Stores GitHub Personal Access Token strictly inside EncryptedSharedPreferences
 * (excluded from cloud backup & device transfer).
 */
class SecureTokenStore(context: Context) : TokenStorage {

    private val prefs: SharedPreferences = createEncryptedPrefs(context.applicationContext)

    private val _tokenFlow = MutableStateFlow(readCleanToken())
    override val tokenFlow: StateFlow<String?> = _tokenFlow.asStateFlow()

    init {
        TokenRedactor.setActiveToken(_tokenFlow.value)
    }

    private fun readCleanToken(): String? =
        prefs.getString(KEY_PAT, null)?.trim()?.takeIf { it.isNotEmpty() }

    override fun getToken(): String? = _tokenFlow.value

    override fun saveToken(token: String) {
        val clean = token.trim()
        prefs.edit().putString(KEY_PAT, clean).apply()
        TokenRedactor.setActiveToken(clean)
        _tokenFlow.value = clean
    }

    override fun clearToken() {
        prefs.edit().remove(KEY_PAT).apply()
        TokenRedactor.setActiveToken(null)
        _tokenFlow.value = null
    }

    override fun getDefaultRepo(): String? =
        prefs.getString(KEY_DEFAULT_REPO, null)?.trim()?.takeIf { it.contains("/") }

    override fun setDefaultRepo(repoFullName: String?) {
        val clean = repoFullName?.trim()?.takeIf { it.contains("/") }
        if (clean == null) {
            prefs.edit().remove(KEY_DEFAULT_REPO).apply()
        } else {
            prefs.edit().putString(KEY_DEFAULT_REPO, clean).apply()
        }
    }

    override fun getRefreshIntervalSeconds(): Int =
        prefs.getInt(KEY_REFRESH_INTERVAL_SEC, DEFAULT_REFRESH_INTERVAL_SEC).coerceIn(5, 120)

    override fun setRefreshIntervalSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_REFRESH_INTERVAL_SEC, seconds.coerceIn(5, 120)).apply()
    }

    override fun isAutoRefreshEnabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_REFRESH_ENABLED, true)

    override fun setAutoRefreshEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_REFRESH_ENABLED, enabled).apply()
    }

    override fun isOfflineCacheEnabled(): Boolean =
        prefs.getBoolean(KEY_OFFLINE_CACHE_ENABLED, true)

    override fun setOfflineCacheEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OFFLINE_CACHE_ENABLED, enabled).apply()
    }

    companion object {
        const val PREFS_NAME = "gitdeck_secure_prefs"
        private const val KEY_PAT = "github_pat"
        private const val KEY_DEFAULT_REPO = "default_repo"
        private const val KEY_REFRESH_INTERVAL_SEC = "refresh_interval_sec"
        private const val KEY_AUTO_REFRESH_ENABLED = "auto_refresh_enabled"
        private const val KEY_OFFLINE_CACHE_ENABLED = "offline_cache_enabled"
        const val DEFAULT_REFRESH_INTERVAL_SEC = 5

        private fun createEncryptedPrefs(appContext: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                appContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }
}
