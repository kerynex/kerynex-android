package io.github.kerynex.android.modules.login

import androidx.annotation.StringRes
import io.github.kerynex.android.core.CoreCode
import io.github.kerynex.android.core.CoreException
import io.github.kerynex.android.R
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.SyncManager
import io.github.kerynex.android.core.isRetryableBackgroundRpcError
import io.github.kerynex.android.core.managers.AuthManager
import io.github.kerynex.android.widgets.businessErrorResource
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@StringRes
internal fun loginErrorResource(error: Throwable, @StringRes fallback: Int): Int {
  error.businessErrorResource()
    ?.let { return it }
  if (error.isRetryableBackgroundRpcError()) {
    return R.string.login_request_failed
  }
  if (error is CoreException && CoreCode.RESOURCE_EXHAUSTED == error.code) {
    return R.string.login_try_later
  }
  return fallback
}

enum class LoginStep { INPUT_IDENTITY, INPUT_CODE, NEW_PASSWORD }

data class LoginUiState(
  val codeFailures: Int = 0,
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
  val serverApiBaseURL: String = "",
  val defaultServerApiBaseURL: String = "",
  val isCustomServer: Boolean = false,
  val showServerConfig: Boolean = false,
  val serverConfigError: Int? = null
)

class LoginPresenter @Inject constructor(
  private val authManager: AuthManager,
  private val sync: javax.inject.Provider<SyncManager>
) : Presenter() {

  private val _uiState = MutableStateFlow(LoginUiState())
  val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

  private var configJob: kotlinx.coroutines.Job? = null
  private var countdownJob: kotlinx.coroutines.Job? = null
  private var resetToken = ""
  private var verifyToken: String = ""
  private var lastIdentityValue: String = ""

  fun start() {
    scope.launch(Dispatchers.IO) {
      loadServerConfigState()
      loadClientConfig()
    }
  }

  fun retryClientConfig() {
    if (!_uiState.value.configLoading) {
      loadClientConfig()
    }
  }

  private fun loadClientConfig() {
    _uiState.value = _uiState.value.copy(configLoading = true, error = null)
    configJob?.cancel()
    configJob = scope.launch(Dispatchers.IO) {
      try {
        val config = authManager.getClientConfig()
        kotlinx.coroutines.currentCoroutineContext()
          .ensureActive()
        authManager.applyDiscoveredWsURL(config.wsURL)
        _uiState.value = _uiState.value.copy(
          phoneEnabled = config.phoneEnabled,
          emailEnabled = config.emailEnabled,
          useEmail = config.emailEnabled && !config.phoneEnabled,
          configLoading = false,
          configLoaded = true
        )
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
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
      serverApiBaseURL = config.apiBaseURL,
      defaultServerApiBaseURL = config.defaultApiBaseURL,
      isCustomServer = config.isCustom,
      serverConfigError = null
    )
  }

  fun toggleLoginMethod() {
    if (_uiState.value.isLoading || LoginStep.INPUT_IDENTITY != _uiState.value.step) {
      return
    }
    if (!_uiState.value.phoneEnabled || !_uiState.value.emailEnabled) {
      return
    }
    _uiState.value = _uiState.value.copy(
      useEmail = !_uiState.value.useEmail,
      error = null
    )
  }

  fun requestCode(identityValue: String) = sendCode(identityValue, false)

  fun beginReset() {
    val state = _uiState.value
    if (!state.emailEnabled || state.isLoading || LoginStep.INPUT_IDENTITY != state.step) {
      return
    }
    // A phone number cannot be used as the password recovery destination.
    _uiState.value = state.copy(useEmail = true, resetting = true, resetEmail = "", error = null)
  }

  fun requestReset(email: String) = sendCode(email, true)

  private fun sendCode(identity: String, resetting: Boolean) {
    val state = _uiState.value
    if (state.isLoading || LoginStep.NEW_PASSWORD == state.step) {
      return
    }
    val kind = if (state.useEmail) 1 else 2
    val enabled = if (state.useEmail) state.emailEnabled else state.phoneEnabled
    if (!enabled || (resetting && !state.useEmail)) {
      return
    }
    _uiState.value = state.copy(isLoading = true, error = null)
    scope.launch {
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
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(isLoading = false, error = loginErrorResource(x, R.string.login_send_failed))
      }
    }
  }

  fun resendCode() {
    val state = _uiState.value
    if (0 < state.countdown || LoginStep.INPUT_CODE != state.step || lastIdentityValue.isBlank()) {
      return
    }
    sendCode(lastIdentityValue, state.resetting)
  }

  fun verifyCode(code: String) {
    val state = _uiState.value
    if (state.isLoading || LoginStep.INPUT_CODE != state.step) {
      return
    }
    _uiState.value = state.copy(isLoading = true, error = null)
    scope.launch {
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
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        val message = loginErrorResource(x, R.string.login_verify_failed)
        val failures = state.codeFailures + if (R.string.login_verify_failed == message) 1 else 0
        _uiState.value = _uiState.value.copy(isLoading = false, error = message, codeFailures = failures)
      }
    }
  }

  fun confirmReset(password: String) {
    val state = _uiState.value
    if (state.isLoading || LoginStep.NEW_PASSWORD != state.step || resetToken.isBlank()) {
      return
    }
    _uiState.value = state.copy(isLoading = true, error = null)
    scope.launch {
      try {
        authManager.confirmPasswordReset(resetToken, password)
        returnToSignIn(lastIdentityValue)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = state.copy(isLoading = false, error = loginErrorResource(x, R.string.login_reset_failed))
      }
    }
  }

  fun loginWithPassword(identityValue: String, password: String) {
    val state = _uiState.value
    val identityType = if (state.useEmail) 1 else 2
    if (state.isLoading || LoginStep.INPUT_IDENTITY != state.step) {
      return
    }
    if (identityValue.isBlank() || password.isBlank()) {
      return
    }
    _uiState.value = state.copy(isLoading = true, error = null)
    scope.launch(Dispatchers.IO) {
      try {
        val result = authManager.loginPassword(identityType, identityValue, password)
        ensureActive()
        activateSession(result)
        _uiState.value = _uiState.value.copy(isLoading = false, isLoggedIn = true)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(isLoading = false, error = loginErrorResource(x, R.string.login_password_failed))
      }
    }
  }

  private fun activateSession(result: io.github.kerynex.android.core.LoginResult) {
    val syncManager = sync.get()
    syncManager.initialize()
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

  fun goBack() = returnToSignIn("")

  private fun returnToSignIn(resetEmail: String) {
    countdownJob?.cancel()
    resetToken = ""
    verifyToken = ""
    lastIdentityValue = ""
    _uiState.value = _uiState.value.copy(
      step = LoginStep.INPUT_IDENTITY,
      isLoading = false,
      countdown = 0,
      resetting = false,
      resetEmail = resetEmail,
      error = null,
      codeDestination = ""
    )
  }

  fun showServerConfig() {
    if (_uiState.value.isLoading || LoginStep.INPUT_IDENTITY != _uiState.value.step) {
      return
    }
    loadServerConfigState()
    _uiState.value = _uiState.value.copy(showServerConfig = true, serverConfigError = null)
  }

  fun hideServerConfig() {
    _uiState.value = _uiState.value.copy(showServerConfig = false, serverConfigError = null)
  }

  fun saveServerApiBaseURL(apiBaseURL: String) {
    scope.launch(Dispatchers.IO) {
      try {
        authManager.setServerApiBaseURL(apiBaseURL)
        loadServerConfigState()
        _uiState.value = _uiState.value.copy(showServerConfig = false)
        loadClientConfig()
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(
          serverConfigError = R.string.server_save_error
        )
      }
    }
  }

  fun resetServerConfig() {
    scope.launch(Dispatchers.IO) {
      try {
        authManager.resetServerConfig()
        loadServerConfigState()
        _uiState.value = _uiState.value.copy(showServerConfig = false)
        loadClientConfig()
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(
          serverConfigError = R.string.server_reset_error
        )
      }
    }
  }

  fun clearError() {
    _uiState.value = _uiState.value.copy(error = null)
  }

  private fun startCountdown() {
    countdownJob?.cancel()
    countdownJob = scope.launch {
      var remaining = _uiState.value.countdown
      while (0 < remaining) {
        delay(1000.milliseconds)
        --remaining
        _uiState.value = _uiState.value.copy(countdown = remaining)
      }
    }
  }
}
