package io.github.kerynex.android.core.managers

import io.github.kerynex.android.core.CoreConfiguration
import io.github.kerynex.android.core.ClientConfigData
import io.github.kerynex.android.core.EndpointURLs
import io.github.kerynex.android.core.LoginResult
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.ServerConfigData
import io.github.kerynex.android.core.VerifyCodeData
import io.github.kerynex.android.client.AuthApi
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthManager @Inject constructor(
  private val authApi: AuthApi,
  private val secureStorage: SecureStorage,
  private val defaults: CoreConfiguration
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
    val savedApiBaseURL = secureStorage.getApiBaseURL()
      ?.takeIf { it.isNotBlank() }
    val savedWsURL = secureStorage.getWsURL()
      ?.takeIf { it.isNotBlank() }
    val apiBaseURL = savedApiBaseURL ?: defaults.baseURL
    val wsURL = savedWsURL ?: if (savedApiBaseURL != null) {
      EndpointURLs.deriveWsURL(apiBaseURL)
    } else {
      defaults.gatewayURL
    }
    return ServerConfigData(
      apiBaseURL = apiBaseURL,
      wsURL = wsURL,
      defaultApiBaseURL = defaults.baseURL,
      defaultWsURL = defaults.gatewayURL,
      isCustom = savedApiBaseURL != null
    )
  }

  fun setServerApiBaseURL(apiBaseURL: String) {
    check(!secureStorage.hasTokens()) { "Sign out before changing servers" }
    val normalizedApiBaseURL = EndpointURLs.normalizeApiBaseURL(apiBaseURL)
    secureStorage.saveServerConfig(normalizedApiBaseURL, EndpointURLs.deriveWsURL(normalizedApiBaseURL))
  }

  fun applyDiscoveredWsURL(wsURL: String?): Boolean {
    val normalizedWsURL = EndpointURLs.gatewayFor(getServerConfig().apiBaseURL, wsURL?.takeIf { it.isNotBlank() } ?: return false)
    if (normalizedWsURL == getServerConfig().wsURL) return false
    secureStorage.saveWsURL(normalizedWsURL)
    return true
  }

  fun resetServerConfig() {
    check(!secureStorage.hasTokens()) { "Sign out before changing servers" }
    secureStorage.clearServerConfig()
  }

  fun isAuthenticated(): Boolean = secureStorage.hasTokens() && secureStorage.getUserId() > 0

  suspend fun logout(session: NotificationSession? = null) = authApi.logout(session)

  suspend fun logoutAll(session: NotificationSession? = null) = authApi.logoutAll(session)

  suspend fun setupPassword(password: String) = authApi.setupPassword(password)

  suspend fun changePassword(oldPassword: String, newPassword: String) =
    authApi.changePassword(oldPassword, newPassword)
}
