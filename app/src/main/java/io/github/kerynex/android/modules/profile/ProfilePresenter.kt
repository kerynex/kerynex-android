package io.github.kerynex.android.modules.profile

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.ProfileData
import io.github.kerynex.android.core.managers.UserManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ProfileUiState(
  val profile: ProfileData? = null,
  val isLoading: Boolean = false,
  val error: String? = null
)

class ProfilePresenter @Inject constructor(
  private val userManager: UserManager
) : Presenter() {
  private val _uiState = MutableStateFlow(ProfileUiState(isLoading = true))
  val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

  init {
    loadProfile()
  }

  fun loadProfile() {
    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isLoading = true, error = null)
      try {
        _uiState.value = ProfileUiState(profile = userManager.getMyProfile())
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = ProfileUiState(error = x.message)
      }
    }
  }
}
