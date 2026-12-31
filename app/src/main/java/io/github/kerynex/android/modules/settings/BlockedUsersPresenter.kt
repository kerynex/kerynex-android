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
import kotlinx.coroutines.withContext

data class BlockedUsersUiState(
  val users: List<BlockedUserInfo> = emptyList(),
  val isLoading: Boolean = false,
  val failed: Boolean = false
)

data class BlockedUserInfo(
  val userId: Int,
  val nickname: String,
  val username: String,
  val unblocking: Boolean = false,
  val retry: Boolean = false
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

  fun loadBlockedUsers() {
    val state = _uiState.value
    if (state.isLoading || state.users.isNotEmpty()) {
      return
    }
    _uiState.value = BlockedUsersUiState(isLoading = true)
    scope.launch {
      try {
        val users = withContext(Dispatchers.IO) {
          val userIds = contactManager.getBlockedUsers()
          if (userIds.isEmpty()) {
            return@withContext emptyList<BlockedUserInfo>()
          }
          val infoMap = userManager.batchGetUserInfo(userIds)
            .associateBy { it.userId }
          userIds.map { id ->
            val info = infoMap[id]
            BlockedUserInfo(id, info?.nickname.orEmpty(), info?.username.orEmpty())
          }
        }
        _uiState.value = BlockedUsersUiState(users = users)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = BlockedUsersUiState(failed = true)
      }
    }
  }

  fun unblock(userId: Int) {
    if (_uiState.value.users.none { userId == it.userId && !it.unblocking }) {
      return
    }
    setUnblocking(userId, true)
    scope.launch {
      try {
        withContext(Dispatchers.IO) { contactManager.unblockUser(userId) }
        // A full refetch here could restore a row removed by a later unblock.
        val remaining = _uiState.value.users.filterNot { userId == it.userId }
        _uiState.value = BlockedUsersUiState(users = remaining)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        setUnblocking(userId, false)
      }
    }
  }

  private fun setUnblocking(userId: Int, pending: Boolean) {
    val users = _uiState.value.users.map { user ->
      if (userId == user.userId) user.copy(unblocking = pending, retry = !pending) else user
    }
    _uiState.value = BlockedUsersUiState(users = users)
  }
}
