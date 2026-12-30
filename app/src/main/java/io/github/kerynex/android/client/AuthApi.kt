package io.github.kerynex.android.client

import com.api.v1.GetClientConfigRequest
import com.api.v1.IdentityType
import com.api.v1.LoginPasswordResponse
import com.api.v1.LogoutAllRequest
import com.api.v1.LogoutRequest
import com.api.v1.VerifyCodeResponse
import com.api.v1.changePasswordRequest
import com.api.v1.loginPasswordRequest
import com.api.v1.refreshTokenRequest
import com.api.v1.requestVerifyCodeRequest
import com.api.v1.resetPasswordRequestRequest
import com.api.v1.resetPasswordVerifyRequest
import com.api.v1.resetPasswordConfirmRequest
import com.api.v1.setupPasswordRequest
import com.api.v1.verifyCodeRequest
import io.github.kerynex.android.core.ClientConfigData
import io.github.kerynex.android.core.ServiceFeatures
import io.github.kerynex.android.core.LoginResult
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.VerifyCodeData
import io.github.kerynex.android.core.NotificationSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthApi @Inject constructor(
    private val apiClientFactory: ApiClientFactory,
    private val deviceInfoFactory: DeviceInfoFactory,
    private val headers: RpcHeaders,
    private val secureStorage: SecureStorage
) {
    suspend fun getClientConfig(): ClientConfigData {
        val api = apiClientFactory.currentConfig().apiBaseUrl
        val result = apiClientFactory.createClients()
            .auth
            .getClientConfig(
                request = GetClientConfigRequest.getDefaultInstance(),
                headers = headers.current(includeAuth = false)
            )
        val response = result.requireMessage()
        result.success { apiClientFactory.updateFeatures(api, ServiceFeatures.fromHeaders(it.headers)) }

        return ClientConfigData(
            phoneEnabled = response.login.phoneEnabled,
            emailEnabled = response.login.emailEnabled,
            wsUrl = response.gateway.wsUrl.takeIf { it.isNotBlank() },
            reactions = response.reactions
        )
    }

    suspend fun requestVerifyCode(identityType: Int, identityValue: String): VerifyCodeData {
        val response = apiClientFactory.createClients()
            .auth
            .requestVerifyCode(
                request = requestVerifyCodeRequest {
                    this.identityType = requireIdentityType(identityType)
                    this.identityValue = identityValue
                },
                headers = headers.current(includeAuth = false)
            )
            .requireMessage()

        return VerifyCodeData(
            verifyToken = response.verifyToken,
            expiresIn = response.expiresIn
        )
    }

    suspend fun requestPasswordReset(kind: Int, identity: String): VerifyCodeData {
        val response = apiClientFactory.createClients().auth.resetPasswordRequest(
            resetPasswordRequestRequest {
                identityType = requireIdentityType(kind)
                identityValue = identity
            },
            headers.current(includeAuth = false)
        ).requireMessage()
        return VerifyCodeData(verifyToken = response.verifyToken, expiresIn = response.expiresIn)
    }

    suspend fun verifyPasswordReset(token: String, digits: String): String =
        apiClientFactory.createClients().auth.resetPasswordVerify(
            resetPasswordVerifyRequest { verifyToken = token; code = digits },
            headers.current(includeAuth = false)
        ).requireMessage().resetToken

    suspend fun confirmPasswordReset(token: String, password: String) {
        apiClientFactory.createClients().auth.resetPasswordConfirm(
            resetPasswordConfirmRequest { resetToken = token; newPassword = password },
            headers.current(includeAuth = false)
        ).requireMessage()
    }

    suspend fun verifyCode(verifyToken: String, code: String): LoginResult {
        val response = apiClientFactory.createClients()
            .auth
            .verifyCode(
                request = verifyCodeRequest {
                    this.verifyToken = verifyToken
                    this.code = code
                    deviceInfo = deviceInfoFactory.create()
                },
                headers = headers.current(includeAuth = false)
            )
            .requireMessage()

        return response.toLoginResult()
    }

    suspend fun loginPassword(identityType: Int, identityValue: String, password: String): LoginResult {
        val response = apiClientFactory.createClients()
            .auth
            .loginPassword(
                request = loginPasswordRequest {
                    this.identityType = requireIdentityType(identityType)
                    this.identityValue = identityValue
                    this.password = password
                    deviceInfo = deviceInfoFactory.create()
                },
                headers = headers.current(includeAuth = false)
            )
            .requireMessage()

        return response.toLoginResult()
    }

    private val refreshMutex = Mutex()

    suspend fun refreshAccessToken(
        login: NotificationSession? = NotificationSession.current(secureStorage),
        rejected: String? = secureStorage.getAccessToken()
    ): Boolean = refreshMutex.withLock {
        val userId = login?.owner ?: return false
        val refreshToken = synchronized(secureStorage) {
            if (!login.matches(secureStorage)) return false
            if (rejected != secureStorage.getAccessToken()) return true
            secureStorage.getRefreshToken()?.takeIf { it.isNotBlank() } ?: return false
        }
        val response = apiClientFactory.createClients()
            .auth
            .refreshToken(
                request = refreshTokenRequest {
                    this.refreshToken = refreshToken
                },
                headers = headers.current(includeAuth = false)
            )
            .requireMessage()

        synchronized(secureStorage) {
            if (!login.matches(secureStorage) || secureStorage.getRefreshToken() != refreshToken) return false
            secureStorage.saveTokens(response.accessToken, response.refreshToken, response.expiresIn, userId)
        }
        return true
    }

    suspend fun logout() {
        apiClientFactory.createClients()
            .auth
            .logout(
                request = LogoutRequest.getDefaultInstance(),
                headers = headers.current()
            )
            .requireMessage()
    }

    suspend fun logoutAll() {
        apiClientFactory.createClients()
            .auth
            .logoutAll(
                request = LogoutAllRequest.getDefaultInstance(),
                headers = headers.current()
            )
            .requireMessage()
    }

    suspend fun setupPassword(password: String) {
        apiClientFactory.createClients()
            .auth
            .setupPassword(
                request = setupPasswordRequest {
                    newPassword = password
                },
                headers = headers.current()
            )
            .requireMessage()
    }

    suspend fun changePassword(oldPassword: String, newPassword: String) {
        apiClientFactory.createClients()
            .auth
            .changePassword(
                request = changePasswordRequest {
                    this.oldPassword = oldPassword
                    this.newPassword = newPassword
                },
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

    private fun VerifyCodeResponse.toLoginResult(): LoginResult {
        return LoginResult(
            userId = userId,
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresIn = expiresIn,
            isNewUser = isNewUser
        )
    }

    private fun LoginPasswordResponse.toLoginResult(): LoginResult {
        return LoginResult(
            userId = userId,
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresIn = expiresIn,
            isNewUser = false
        )
    }

}
