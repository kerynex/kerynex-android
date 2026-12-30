package io.github.kerynex.android.modules.profile

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.managers.UserManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class UserProfileState(
  val user: ContactData? = null,
  val failed: Boolean = false
)

class UserProfilePresenter @Inject constructor(
  private val users: UserManager
) : Presenter() {
  private val state = MutableStateFlow(UserProfileState())
  val uiState = state.asStateFlow()
  private var request: Job? = null

  fun load(userId: Int) {
    if (request?.isActive ?: false) {
      return
    }
    state.value = state.value.copy(failed = false)
    request = scope.launch(Dispatchers.IO) {
      try {
        runCatching { users.getCachedPublicProfile(userId) }
          .getOrNull()
          ?.let { state.value = UserProfileState(it) }
        ensureActive()
        state.value = UserProfileState(users.refreshPublicProfile(userId))
      } catch (x: Throwable) {
        ensureActive()
        state.value = state.value.copy(failed = true)
      }
    }
  }
}
