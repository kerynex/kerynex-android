package io.github.kerynex.android.modules.profile

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.managers.UserManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class EditProfileUiState(
  val nickname: String = "",
  val signature: String = "",
  val username: String = "",
  val canChangeUsername: Boolean = false,
  val isSaving: Boolean = false,
  val saved: Boolean = false,
  val error: String? = null
)

class EditProfilePresenter @Inject constructor(
  private val userManager: UserManager
) : Presenter() {

  private val _uiState = MutableStateFlow(EditProfileUiState())
  val uiState: StateFlow<EditProfileUiState> = _uiState.asStateFlow()

  init {
    loadProfile()
  }

  private fun loadProfile() {
    scope.launch(Dispatchers.IO) {
      val profile = userManager.getMyProfile() ?: return@launch
      _uiState.value = _uiState.value.copy(
        nickname = profile.nickname,
        signature = profile.signature,
        username = profile.username
      )
    }
  }

  fun setNickname(value: String) { _uiState.value = _uiState.value.copy(nickname = value) }
  fun setSignature(value: String) { _uiState.value = _uiState.value.copy(signature = value) }
  fun setUsername(value: String) { _uiState.value = _uiState.value.copy(username = value) }

  fun save() {
    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isSaving = true, error = null)
      try {
        userManager.updateProfile(
          nickname = _uiState.value.nickname,
          signature = _uiState.value.signature
        )
        _uiState.value = _uiState.value.copy(isSaving = false, saved = true)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(isSaving = false, error = x.message)
      }
    }
  }
}
