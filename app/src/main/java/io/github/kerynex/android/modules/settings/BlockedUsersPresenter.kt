package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.core.managers.UserManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class BlockedUsersUiState(
  val users: List<BlockedUserInfo> = emptyList(),
  val isLoading: Boolean = false
)

data class BlockedUserInfo(
  val userId: Int,
  val nickname: String,
  val username: String
)

class BlockedUsersPresenter @Inject constructor(
  private val contactManager: ContactManager,
  private val userManager: UserManager
) : Presenter() {

  private val _uiState = MutableStateFlow(BlockedUsersUiState())
  val uiState: StateFlow<BlockedUsersUiState> = _uiState.asStateFlow()

  init {
    loadBlockedUsers()
  }

  private fun loadBlockedUsers() {
    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isLoading = true)
      try {
        val userIds = contactManager.getBlockedUsers()
        if (userIds.isEmpty()) {
          _uiState.value = BlockedUsersUiState()
          return@launch
        }
        val infos = userManager.batchGetUserInfo(userIds)
        val infoMap = infos.associateBy { it.userId }
        val users = userIds.map { id ->
          val info = infoMap[id]
          BlockedUserInfo(
            userId = id,
            nickname = info?.nickname ?: "",
            username = info?.username ?: "user_$id"
          )
        }
        _uiState.value = BlockedUsersUiState(users = users)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = BlockedUsersUiState()
      }
    }
  }

  fun unblock(userId: Int) {
    scope.launch(Dispatchers.IO) {
      try {
        contactManager.unblockUser(userId)
        loadBlockedUsers()
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
      }
    }
  }
}
