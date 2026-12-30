package io.github.kerynex.android.core.managers

import io.github.kerynex.android.BuildConfig
import io.github.kerynex.android.core.ClientConfigData
import io.github.kerynex.android.core.EndpointUrls
import io.github.kerynex.android.core.LoginResult
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.ServerConfigData
import io.github.kerynex.android.core.VerifyCodeData
import io.github.kerynex.android.client.AuthApi
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthManager @Inject constructor(
    private val authApi: AuthApi,
    private val secureStorage: SecureStorage
) {
    suspend fun getClientConfig(): ClientConfigData = authApi.getClientConfig()

    suspend fun requestVerifyCode(identityType: Int, identityValue: String): VerifyCodeData =
        authApi.requestVerifyCode(identityType, identityValue)

    suspend fun requestPasswordReset(kind: Int, identity: String) =
        authApi.requestPasswordReset(kind, identity)

    suspend fun verifyPasswordReset(token: String, code: String) =
        authApi.verifyPasswordReset(token, code)

    suspend fun confirmPasswordReset(token: String, password: String) =
        authApi.confirmPasswordReset(token, password)

    suspend fun verifyCode(verifyToken: String, code: String): LoginResult =
        authApi.verifyCode(verifyToken, code)

    suspend fun loginPassword(identityType: Int, identityValue: String, password: String): LoginResult =
        authApi.loginPassword(identityType, identityValue, password)

    suspend fun refreshAccessToken(): Boolean = authApi.refreshAccessToken()

    fun restoreSession(accessToken: String, refreshToken: String, expiresIn: Int, userId: Int) {
        secureStorage.saveTokens(accessToken, refreshToken, expiresIn, userId)
    }

    fun reopenForUser(userId: Int) {
        // No-op in the generated protocol client path; per-user sync state is keyed elsewhere.
    }

    fun getServerConfig(): ServerConfigData {
        val savedApiBaseUrl = secureStorage.getApiBaseUrl()?.takeIf { it.isNotBlank() }
        val savedWsUrl = secureStorage.getWsUrl()?.takeIf { it.isNotBlank() }
        val apiBaseUrl = savedApiBaseUrl ?: BuildConfig.KERYNEX_API_BASE_URL
        val wsUrl = savedWsUrl ?: if (savedApiBaseUrl != null) {
            EndpointUrls.deriveWsUrl(apiBaseUrl)
        } else {
            BuildConfig.KERYNEX_WS_URL
        }
        return ServerConfigData(
            apiBaseUrl = apiBaseUrl,
            wsUrl = wsUrl,
            defaultApiBaseUrl = BuildConfig.KERYNEX_API_BASE_URL,
            defaultWsUrl = BuildConfig.KERYNEX_WS_URL,
            isCustom = savedApiBaseUrl != null
        )
    }

    fun setServerApiBaseUrl(apiBaseUrl: String) {
        check(!secureStorage.hasTokens()) { "Sign out before changing servers" }
        val normalizedApiBaseUrl = EndpointUrls.normalizeApiBaseUrl(apiBaseUrl)
        secureStorage.saveServerConfig(normalizedApiBaseUrl, EndpointUrls.deriveWsUrl(normalizedApiBaseUrl))
    }

    fun applyDiscoveredWsUrl(wsUrl: String?): Boolean {
        val normalizedWsUrl = EndpointUrls.gatewayFor(getServerConfig().apiBaseUrl, wsUrl?.takeIf { it.isNotBlank() } ?: return false)
        if (normalizedWsUrl == getServerConfig().wsUrl) return false
        secureStorage.saveWsUrl(normalizedWsUrl)
        return true
    }

    fun resetServerConfig() {
        check(!secureStorage.hasTokens()) { "Sign out before changing servers" }
        secureStorage.clearServerConfig()
    }

    fun isAuthenticated(): Boolean = secureStorage.hasTokens() && secureStorage.getUserId() > 0

    suspend fun logout() = authApi.logout()

    suspend fun logoutAll() = authApi.logoutAll()

    suspend fun setupPassword(password: String) = authApi.setupPassword(password)

    suspend fun changePassword(oldPassword: String, newPassword: String) =
        authApi.changePassword(oldPassword, newPassword)
}
