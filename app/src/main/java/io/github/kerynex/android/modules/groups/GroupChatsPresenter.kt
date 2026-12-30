package io.github.kerynex.android.modules.groups

import android.util.Log
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.ConnectionStatus
import io.github.kerynex.android.core.GroupData
import io.github.kerynex.android.core.KerynexError
import io.github.kerynex.android.core.managers.GroupManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

data class GroupChatsUiState(
  val groups: List<GroupData> = emptyList(),
  val isLoading: Boolean = false,
  val error: String? = null
)

class GroupChatsPresenter @Inject constructor(
  private val groupManager: GroupManager,
  private val appEventBus: AppEventBus
) : Presenter() {

  private val _uiState = MutableStateFlow(GroupChatsUiState())
  val uiState: StateFlow<GroupChatsUiState> = _uiState.asStateFlow()

  init {
    loadGroups(fetchIfEmpty = true)
    observeUpdates()
  }

  private fun observeUpdates() {
    appEventBus.conversationsUpdated()
      .onEach { loadGroups() }
      .launchIn(scope)
    appEventBus.connectionStatus
      .filter { ConnectionStatus.CONNECTED == it }
      .onEach { loadGroups(fetchIfEmpty = true) }
      .launchIn(scope)
  }

  private fun loadGroups(fetchIfEmpty: Boolean = false) {
    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isLoading = true, error = null)
      try {
        var groups = groupManager.listGroups()
        if (fetchIfEmpty && groups.isEmpty()) {
          groupManager.fetchGroups()
          groups = groupManager.listGroups()
        }
        Log.i("GroupChats", "Loaded groups: count=${groups.size}")
        _uiState.value = GroupChatsUiState(groups = groups)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        if (x.requiresRelogin()) {
          return@launch
        }
        _uiState.value = GroupChatsUiState(error = x.message)
      }
    }
  }

  fun refresh() {
    loadGroups(fetchIfEmpty = true)
  }

  private fun Throwable.requiresRelogin(): Boolean {
    if (this !is Exception) {
      return false
    }
    if (!KerynexError.requiresRelogin(this)) {
      return false
    }
    appEventBus.emitForceLogout(message ?: "Authentication expired")
    return true
  }
}
