package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.base.Presenter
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
  val message: String? = null,
  val error: String? = null,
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
      _uiState.value = AccountSecurityUiState(error = "Current password is required")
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
        .onFailure { _uiState.value = AccountSecurityUiState(error = it.message) }
    }
  }

  private fun runAction(action: suspend () -> Unit) {
    scope.launch(Dispatchers.IO) {
      _uiState.value = AccountSecurityUiState(isSaving = true)
      runCatching { action() }
        .onSuccess { _uiState.value = AccountSecurityUiState(message = "Password updated") }
        .onFailure { _uiState.value = AccountSecurityUiState(error = it.message) }
    }
  }

  private fun validate(password: String, confirmation: String): Boolean {
    val error = when {
      8 > password.length      -> "Password must contain at least 8 characters"
      password != confirmation -> "Passwords do not match"
      else                     -> null
    }
    if (null != error) {
      _uiState.value = AccountSecurityUiState(error = error)
    }
    return null == error
  }
}
