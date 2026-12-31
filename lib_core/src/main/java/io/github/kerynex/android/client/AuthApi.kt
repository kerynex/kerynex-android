package io.github.kerynex.android.client

import com.api.v1.ChangePasswordRequest
import com.api.v1.GetClientConfigRequest
import com.api.v1.IdentityType
import com.api.v1.LogoutAllRequest
import com.api.v1.LogoutRequest
import com.api.v1.RequestVerifyCodeRequest
import com.api.v1.ResetPasswordConfirmRequest
import com.api.v1.ResetPasswordRequestRequest
import com.api.v1.ResetPasswordVerifyRequest
import com.api.v1.SetupPasswordRequest
import io.github.kerynex.android.core.ClientConfigData
import io.github.kerynex.android.core.LoginResult
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.ServiceFeatures
import io.github.kerynex.android.core.VerifyCodeData
import io.github.kerynex.android.core.requestNative
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

@Singleton
class AuthApi @Inject constructor(
  private val apiClientFactory: ApiClientFactory,
  private val deviceInfoFactory: DeviceInfoFactory,
  private val headers: RpcHeaders,
  private val secureStorage: SecureStorage
) {
  suspend fun getClientConfig(): ClientConfigData {
    val api = apiClientFactory.currentConfig().apiBaseURL
    val result = apiClientFactory.createClients()
      .auth
      .getClientConfig(
        request = GetClientConfigRequest.getDefaultInstance(),
        headers = headers.current(includeAuth = false)
      )
    val response = result.requireMessage()
    apiClientFactory.updateFeatures(api, ServiceFeatures.fromHeaders(result.headers))

    return ClientConfigData(
      phoneEnabled = response.login.phoneEnabled,
      emailEnabled = response.login.emailEnabled,
      wsURL = response.gateway.wsUrl.takeIf { it.isNotBlank() },
      reactions = response.reactions.let { io.github.kerynex.android.core.ReactionConfig(it.enabled, it.emojisList.toList(), it.maxPerUser) }
    )
  }

  suspend fun requestVerifyCode(identityType: Int, identityValue: String): VerifyCodeData {
    val response = apiClientFactory.createClients()
      .auth
      .requestVerifyCode(
        request = RequestVerifyCodeRequest.newBuilder()
          .setIdentityType(requireIdentityType(identityType))
          .setIdentityValue(identityValue)
          .build(),
        headers = headers.current(includeAuth = false)
      )
      .requireMessage()

    return VerifyCodeData(
      verifyToken = response.verifyToken,
      expiresIn = response.expiresIn
    )
  }

  suspend fun requestPasswordReset(kind: Int, identity: String): VerifyCodeData {
    val response = apiClientFactory.createClients().auth
      .resetPasswordRequest(
        ResetPasswordRequestRequest.newBuilder()
          .setIdentityType(requireIdentityType(kind))
          .setIdentityValue(identity)
          .build(),
        headers.current(includeAuth = false)
      )
      .requireMessage()
    return VerifyCodeData(verifyToken = response.verifyToken, expiresIn = response.expiresIn)
  }

  suspend fun verifyPasswordReset(token: String, digits: String): String =
    apiClientFactory.createClients().auth
      .resetPasswordVerify(
        ResetPasswordVerifyRequest.newBuilder()
          .setVerifyToken(token)
          .setCode(digits)
          .build(),
        headers.current(includeAuth = false)
      )
      .requireMessage().resetToken

  suspend fun confirmPasswordReset(token: String, password: String) {
    apiClientFactory.createClients().auth
      .resetPasswordConfirm(
        ResetPasswordConfirmRequest.newBuilder()
          .setResetToken(token)
          .setNewPassword(password)
          .build(),
        headers.current(includeAuth = false)
      )
      .requireMessage()
  }

  private fun session(operation: String): JSONObject {
    val config = apiClientFactory.currentConfig()
    return JSONObject()
      .put("op", operation)
      .put("base", config.apiBaseURL)
      .put("device", config.deviceId)
  }

  private suspend fun authenticate(request: JSONObject): LoginResult {
    val response = requestNative(request)
    return LoginResult(
      userId = response.getInt("owner"),
      accessToken = response.getString("access"),
      refreshToken = response.getString("refresh"),
      expiresIn = response.getInt("expires"),
      isNewUser = response.getBoolean("new")
    )
  }

  private fun device(): String {
    val info = deviceInfoFactory.create()
      .toByteArray()
    return Base64.getEncoder()
      .encodeToString(info)
  }

  suspend fun verifyCode(verifyToken: String, code: String) = authenticate(
    session("verify")
      .put("info", device())
      .put("challenge", verifyToken)
      .put("digits", code)
  )

  suspend fun loginPassword(identityType: Int, identityValue: String, password: String) = authenticate(
    session("password")
      .put("info", device())
      .put("kind", identityType)
      .put("identity", identityValue)
      .put("secret", password)
  )

  private val refreshMutex = Mutex()

  suspend fun refreshAccessToken(
    login: NotificationSession? = NotificationSession.current(secureStorage),
    rejected: String? = secureStorage.getAccessToken()
  ): Boolean = refreshMutex.withLock {
    val userId = login?.owner ?: return false
    val refreshToken = synchronized(secureStorage) {
      if (!login.matches(secureStorage)) return false
      if (rejected != secureStorage.getAccessToken()) return true
      secureStorage.getRefreshToken()
        ?.takeIf { it.isNotBlank() } ?: return false
    }
    val response = authenticate(session("refresh")
      .put("owner", userId)
      .put("refresh", refreshToken))

    synchronized(secureStorage) {
      if (!login.matches(secureStorage) || secureStorage.getRefreshToken() != refreshToken) return false
      secureStorage.saveTokens(response.accessToken, response.refreshToken, response.expiresIn, userId)
    }
    return true
  }

  suspend fun logout(session: NotificationSession? = null) {
    apiClientFactory.createClients()
      .auth
      .logout(
        request = LogoutRequest.getDefaultInstance(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun logoutAll(session: NotificationSession? = null) {
    apiClientFactory.createClients()
      .auth
      .logoutAll(
        request = LogoutAllRequest.getDefaultInstance(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun setupPassword(password: String) {
    apiClientFactory.createClients()
      .auth
      .setupPassword(
        request = SetupPasswordRequest.newBuilder()
          .setNewPassword(password)
          .build(),
        headers = headers.current()
      )
      .requireMessage()
  }

  suspend fun changePassword(oldPassword: String, newPassword: String) {
    apiClientFactory.createClients()
      .auth
      .changePassword(
        request = ChangePasswordRequest.newBuilder()
          .setOldPassword(oldPassword)
          .setNewPassword(newPassword)
          .build(),
        headers = headers.current()
      )
      .requireMessage()
  }

  private fun requireIdentityType(value: Int): IdentityType {
    val identityType = IdentityType.forNumber(value)
    require(identityType == IdentityType.IDENTITY_TYPE_EMAIL || identityType == IdentityType.IDENTITY_TYPE_PHONE) {
      "Unsupported identity type: $value"
    }
    return identityType
  }
}
