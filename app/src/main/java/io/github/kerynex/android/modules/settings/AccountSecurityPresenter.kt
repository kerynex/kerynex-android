package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.R
import io.github.kerynex.android.core.SyncManager
import io.github.kerynex.android.core.managers.AuthManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AccountSecurityUiState(
  val isSaving: Boolean = false,
  val message: Int? = null,
  val error: Int? = null,
  val loggedOut: Boolean = false
)

class AccountSecurityPresenter @Inject constructor(
  private val authManager: AuthManager,
  private val syncManager: SyncManager
) : Presenter() {
  private val _uiState = MutableStateFlow(AccountSecurityUiState())
  val uiState: StateFlow<AccountSecurityUiState> = _uiState.asStateFlow()

  fun setupPassword(password: String, confirmation: String) {
    if (!validate(password, confirmation)) {
      return
    }
    runAction { authManager.setupPassword(password) }
  }

  fun changePassword(currentPassword: String, newPassword: String, confirmation: String) {
    if (currentPassword.isBlank()) {
      _uiState.value = AccountSecurityUiState(error = R.string.password_required)
      return
    }
    if (!validate(newPassword, confirmation)) {
      return
    }
    runAction { authManager.changePassword(currentPassword, newPassword) }
  }

  fun logout(allDevices: Boolean) {
    scope.launch(Dispatchers.IO) {
      _uiState.value = AccountSecurityUiState(isSaving = true)
      runCatching { if (allDevices) authManager.logoutAll() else authManager.logout() }
        .onSuccess {
          syncManager.stopSession()
          _uiState.value = AccountSecurityUiState(loggedOut = true)
        }
        .onFailure { _uiState.value = AccountSecurityUiState(error = R.string.request_error) }
    }
  }

  private fun runAction(action: suspend () -> Unit) {
    scope.launch(Dispatchers.IO) {
      _uiState.value = AccountSecurityUiState(isSaving = true)
      runCatching { action() }
        .onSuccess { _uiState.value = AccountSecurityUiState(message = R.string.password_success) }
        .onFailure { _uiState.value = AccountSecurityUiState(error = R.string.request_error) }
    }
  }

  private fun validate(password: String, confirmation: String): Boolean {
    val error = when {
      8 > password.length      -> R.string.password_minimum
      password != confirmation -> R.string.password_mismatch
      else                     -> null
    }
    if (null != error) {
      _uiState.value = AccountSecurityUiState(error = error)
    }
    return null == error
  }
}
