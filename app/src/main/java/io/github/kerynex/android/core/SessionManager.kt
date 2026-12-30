package io.github.kerynex.android.core

import android.util.Log
import io.github.kerynex.android.core.managers.AuthManager
import io.github.kerynex.android.local.LocalDataStore
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionManager @Inject constructor(
    private val authManager: AuthManager,
    private val secureStorage: SecureStorage,
    private val localDataStore: LocalDataStore
) {
    suspend fun tryRestoreSession(): Boolean {
        if (!secureStorage.hasTokens()) {
            clearOrphanedCache()
            return false
        }
        val accessToken = secureStorage.getAccessToken() ?: return false
        if (secureStorage.getRefreshToken() == null) return false
        val userId = secureStorage.getUserId()
        if (userId <= 0) return false
        try {
            authManager.reopenForUser(userId)
        } catch (e: Exception) {
            Log.w("KerynexCore", "Failed to restore saved session", e)
            clearSession()
            localDataStore.clearAll()
            secureStorage.clearCacheOwner()
            return false
        }
        try {
            val config = authManager.getClientConfig()
            authManager.applyDiscoveredWsUrl(config.wsUrl)
        } catch (e: Exception) {
            Log.w("KerynexCore", "Failed to refresh client config during session restore", e)
        }
        // Do not start the previous session if login changed while fetching configuration.
        return currentAccessToken() == accessToken
    }

    fun saveTokens(accessToken: String, refreshToken: String, expiresIn: Int, userId: Int, newLogin: Boolean = false) {
        val previousUserId = secureStorage.getCacheOwnerUserId()
        if (previousUserId > 0 && (previousUserId != userId || !secureStorage.hasTokens())) {
            localDataStore.clearAll()
        }
        secureStorage.saveTokens(accessToken, refreshToken, expiresIn, userId, newLogin)
        secureStorage.setCacheOwnerUserId(userId)
    }

    internal fun currentLogin(): NotificationSession? = NotificationSession.current(secureStorage)

    internal fun clearIfCurrent(login: NotificationSession): Boolean = synchronized(secureStorage) {
        if (!login.matches(secureStorage)) return false
        secureStorage.clearTokens()
        true
    }

    fun clearSession() {
        secureStorage.clearTokens()
    }

    internal fun currentAccessToken(): String? = secureStorage.getAccessToken()

    internal suspend fun refreshAccessToken(): Boolean = authManager.refreshAccessToken()

    fun getUserId(): Int = secureStorage.getUserId()

    private fun clearOrphanedCache() {
        if (secureStorage.getCacheOwnerUserId() <= 0) return
        localDataStore.clearAll()
        secureStorage.clearCacheOwner()
    }
}
