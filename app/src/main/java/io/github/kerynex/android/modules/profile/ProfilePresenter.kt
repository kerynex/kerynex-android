package io.github.kerynex.android.modules.profile

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.ProfileData
import io.github.kerynex.android.core.managers.UserManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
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

  private var request: Job? = null

  init {
    loadProfile()
  }

  fun loadProfile() {
    if (request?.isActive ?: false) {
      return
    }
    request = scope.launch {
      _uiState.value = _uiState.value.copy(isLoading = true, error = null)
      try {
        val profile = withContext(Dispatchers.IO) { checkNotNull(userManager.getMyProfile()) }
        _uiState.value = ProfileUiState(profile = profile)
      } catch (x: Throwable) {
        ensureActive()
        _uiState.value = _uiState.value.copy(isLoading = false, error = x.javaClass.simpleName)
      }
    }
  }
}
