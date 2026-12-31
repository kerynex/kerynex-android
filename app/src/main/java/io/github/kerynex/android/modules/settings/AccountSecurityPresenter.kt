package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.R
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.SyncManager
import io.github.kerynex.android.core.managers.AuthManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

data class AccountSecurityUiState(
  val isSaving: Boolean = false,
  val message: Int? = null,
  val error: Int? = null
)

class AccountSecurityPresenter @Inject constructor(
  private val authManager: AuthManager,
  private val storage: SecureStorage,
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

  internal suspend fun logout(allDevices: Boolean, owner: String): Boolean {
    _uiState.value = AccountSecurityUiState(isSaving = true)
    return try {
      withContext(Dispatchers.IO) {
        val login = NotificationSession.current(storage) ?: return@withContext false
        if (owner != login.id) {
          return@withContext false
        }
        if (allDevices) {
          authManager.logoutAll(login)
        } else {
          authManager.logout(login)
        }
        syncManager.stopSession(login)
      }
    } catch (x: Throwable) {
      kotlinx.coroutines.currentCoroutineContext()
        .ensureActive()
      false
    } finally {
      _uiState.value = AccountSecurityUiState()
    }
  }

  private fun runAction(action: suspend () -> Unit) {
    if (_uiState.value.isSaving) {
      return
    }
    _uiState.value = AccountSecurityUiState(isSaving = true)
    scope.launch(Dispatchers.IO) {
      _uiState.value = try {
        action()
        AccountSecurityUiState(message = R.string.password_success)
      } catch (x: Throwable) {
        ensureActive()
        AccountSecurityUiState(error = R.string.request_error)
      }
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
