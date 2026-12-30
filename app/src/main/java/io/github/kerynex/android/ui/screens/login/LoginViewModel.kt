package io.github.kerynex.android.ui.screens.login

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.connectrpc.Code
import com.connectrpc.ConnectException
import io.github.kerynex.android.R
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.isRetryableBackgroundRpcError
import io.github.kerynex.android.core.SyncManager
import io.github.kerynex.android.core.managers.AuthManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@StringRes
internal fun loginErrorResource(error: Throwable, @StringRes fallback: Int): Int {
    if (error.isRetryableBackgroundRpcError()) return R.string.login_request_failed
    if (error is ConnectException && error.code == Code.RESOURCE_EXHAUSTED) {
        return if (error.message == "VERIFY_CODE_DAILY_LIMIT") {
            R.string.login_limit_today
        } else {
            R.string.login_try_later
        }
    }
    return fallback
}

enum class LoginStep { INPUT_IDENTITY, INPUT_CODE, NEW_PASSWORD }

data class LoginUiState(
    val resetting: Boolean = false,
    val resetEmail: String = "",
    val step: LoginStep = LoginStep.INPUT_IDENTITY,
    val phoneEnabled: Boolean = false,
    val emailEnabled: Boolean = false,
    val configLoading: Boolean = true,
    val configLoaded: Boolean = false,
    val isLoading: Boolean = false,
    @StringRes val error: Int? = null,
    val isLoggedIn: Boolean = false,
    val countdown: Int = 0,
    val useEmail: Boolean = false,
    val codeDestination: String = "",
    val serverApiBaseUrl: String = "",
    val defaultServerApiBaseUrl: String = "",
    val isCustomServer: Boolean = false,
    val showServerConfig: Boolean = false,
    val serverConfigError: String? = null
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authManager: AuthManager,
    private val secureStorage: SecureStorage,
    private val syncManager: SyncManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var countdownJob: kotlinx.coroutines.Job? = null
    private var resetToken = ""
    private var verifyToken: String = ""
    private var lastIdentityValue: String = ""

    init {
        loadServerConfigState()
        checkExistingSession()
        loadClientConfig()
    }

    private fun checkExistingSession() {
        if (secureStorage.hasTokens() && secureStorage.getUserId() > 0) {
            _uiState.value = _uiState.value.copy(isLoggedIn = true)
        }
    }

    fun retryClientConfig() {
        if (!_uiState.value.configLoading) loadClientConfig()
    }

    private fun loadClientConfig() {
        _uiState.value = _uiState.value.copy(configLoading = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val config = authManager.getClientConfig()
                authManager.applyDiscoveredWsUrl(config.wsUrl)
                _uiState.value = _uiState.value.copy(
                    phoneEnabled = config.phoneEnabled,
                    emailEnabled = config.emailEnabled,
                    useEmail = config.emailEnabled && !config.phoneEnabled,
                    configLoading = false,
                    configLoaded = true
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    phoneEnabled = false,
                    emailEnabled = false,
                    configLoading = false,
                    configLoaded = false,
                    error = null
                )
            }
        }
    }

    private fun loadServerConfigState() {
        val config = authManager.getServerConfig()
        _uiState.value = _uiState.value.copy(
            serverApiBaseUrl = config.apiBaseUrl,
            defaultServerApiBaseUrl = config.defaultApiBaseUrl,
            isCustomServer = config.isCustom,
            serverConfigError = null
        )
    }

    fun toggleLoginMethod() {
        if (_uiState.value.isLoading || _uiState.value.step != LoginStep.INPUT_IDENTITY) return
        if (!_uiState.value.phoneEnabled || !_uiState.value.emailEnabled) return
        _uiState.value = _uiState.value.copy(
            useEmail = !_uiState.value.useEmail,
            error = null
        )
    }

    fun requestCode(identityValue: String) = sendCode(identityValue, false)

    fun requestReset(email: String) = sendCode(email, true)

    private fun sendCode(identity: String, resetting: Boolean) {
        val state = _uiState.value
        if (state.isLoading || state.step == LoginStep.NEW_PASSWORD) return
        val kind = if (state.useEmail) 1 else 2
        val enabled = if (state.useEmail) state.emailEnabled else state.phoneEnabled
        if (!enabled || (resetting && !state.useEmail)) return
        _uiState.value = state.copy(isLoading = true, error = null)
        viewModelScope.launch {
            try {
                val result = if (resetting) {
                    authManager.requestPasswordReset(kind, identity)
                } else {
                    authManager.requestVerifyCode(kind, identity)
                }
                verifyToken = result.verifyToken
                lastIdentityValue = identity
                _uiState.value = _uiState.value.copy(
                    step = LoginStep.INPUT_CODE,
                    resetting = resetting,
                    resetEmail = "",
                    isLoading = false,
                    countdown = result.expiresIn.coerceAtMost(60),
                    codeDestination = maskLoginDestination(identity, state.useEmail)
                )
                startCountdown()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isLoading = false, error = loginErrorResource(e, R.string.login_send_failed))
            }
        }
    }

    fun resendCode() {
        val state = _uiState.value
        if (state.countdown > 0 || state.step != LoginStep.INPUT_CODE || lastIdentityValue.isBlank()) return
        sendCode(lastIdentityValue, state.resetting)
    }

    fun verifyCode(code: String) {
        val state = _uiState.value
        if (state.isLoading || state.step != LoginStep.INPUT_CODE) return
        _uiState.value = state.copy(isLoading = true, error = null)
        viewModelScope.launch {
            try {
                if (state.resetting) {
                    resetToken = authManager.verifyPasswordReset(verifyToken, code)
                    countdownJob?.cancel()
                    _uiState.value = state.copy(step = LoginStep.NEW_PASSWORD, isLoading = false, error = null)
                } else {
                    val result = authManager.verifyCode(verifyToken, code)
                    kotlinx.coroutines.withContext(Dispatchers.IO) { activateSession(result) }
                    _uiState.value = _uiState.value.copy(isLoading = false, isLoggedIn = true)
                }
                verifyToken = ""
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isLoading = false, error = loginErrorResource(e, R.string.login_verify_failed))
            }
        }
    }

    fun confirmReset(password: String) {
        val state = _uiState.value
        if (state.isLoading || state.step != LoginStep.NEW_PASSWORD || resetToken.isBlank()) return
        _uiState.value = state.copy(isLoading = true, error = null)
        viewModelScope.launch {
            try {
                authManager.confirmPasswordReset(resetToken, password)
                val email = lastIdentityValue
                goBack()
                _uiState.value = _uiState.value.copy(resetEmail = email)
            } catch (e: Exception) {
                _uiState.value = state.copy(isLoading = false, error = loginErrorResource(e, R.string.login_reset_failed))
            }
        }
    }

    fun loginWithPassword(identityValue: String, password: String) {
        val state = _uiState.value
        val identityType = if (state.useEmail) 1 else 2
        if (state.isLoading || state.step != LoginStep.INPUT_IDENTITY) return
        if (identityValue.isBlank() || password.isBlank()) return
        _uiState.value = state.copy(isLoading = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { authManager.loginPassword(identityType, identityValue, password) }
                .onSuccess { result ->
                    activateSession(result)
                    _uiState.value = _uiState.value.copy(isLoading = false, isLoggedIn = true)
                }
                .onFailure { error ->
                    _uiState.value = _uiState.value.copy(isLoading = false, error = loginErrorResource(error, R.string.login_password_failed))
                }
        }
    }

    private fun activateSession(result: io.github.kerynex.android.core.LoginResult) {
        syncManager.saveTokens(
            result.accessToken,
            result.refreshToken,
            result.expiresIn,
            result.userId
        )
        authManager.reopenForUser(result.userId)
        authManager.restoreSession(
            result.accessToken,
            result.refreshToken,
            result.expiresIn,
            result.userId
        )
        syncManager.startSession()
    }

    fun goBack() {
        countdownJob?.cancel()
        resetToken = ""
        verifyToken = ""
        lastIdentityValue = ""
        _uiState.value = _uiState.value.copy(
            step = LoginStep.INPUT_IDENTITY,
            isLoading = false,
            countdown = 0,
            resetting = false,
            resetEmail = "",
            error = null,
            codeDestination = ""
        )
    }

    fun showServerConfig() {
        if (_uiState.value.isLoading || _uiState.value.step != LoginStep.INPUT_IDENTITY) return
        loadServerConfigState()
        _uiState.value = _uiState.value.copy(showServerConfig = true, serverConfigError = null)
    }

    fun hideServerConfig() {
        _uiState.value = _uiState.value.copy(showServerConfig = false, serverConfigError = null)
    }

    fun saveServerApiBaseUrl(apiBaseUrl: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                authManager.setServerApiBaseUrl(apiBaseUrl)
                loadServerConfigState()
                _uiState.value = _uiState.value.copy(showServerConfig = false)
                loadClientConfig()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    serverConfigError = e.message ?: "Failed to save server address"
                )
            }
        }
    }

    fun resetServerConfig() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                authManager.resetServerConfig()
                loadServerConfigState()
                _uiState.value = _uiState.value.copy(showServerConfig = false)
                loadClientConfig()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    serverConfigError = e.message ?: "Failed to reset server address"
                )
            }
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    private fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            var remaining = _uiState.value.countdown
            while (remaining > 0) {
                delay(1000)
                remaining--
                _uiState.value = _uiState.value.copy(countdown = remaining)
            }
        }
    }
}
