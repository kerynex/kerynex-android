package io.github.kerynex.android.modules.friends

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.PendingRequestData
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.data.repository.ContactRepository
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

data class FriendRequestsUiState(
  val requests: List<PendingRequestData> = emptyList(),
  val isLoading: Boolean = false,
  val error: String? = null
)

class FriendRequestsPresenter @Inject constructor(
  private val contactManager: ContactManager,
  private val contactRepository: ContactRepository,
  private val appEventBus: AppEventBus
) : Presenter() {

  private val _uiState = MutableStateFlow(FriendRequestsUiState())
  val uiState: StateFlow<FriendRequestsUiState> = _uiState.asStateFlow()

  init {
    contactRepository.observePendingRequests()
      .onEach { requests ->
        _uiState.value = FriendRequestsUiState(requests = requests)
      }
      .launchIn(scope)
    loadRequests()
    observeUpdates()
  }

  private fun observeUpdates() {
    appEventBus.contactsUpdated()
      .onEach { loadRequests() }
      .launchIn(scope)
  }

  fun loadRequests() {
    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isLoading = true)
      try {
        val requests = contactManager.getPendingRequests()
        _uiState.value = FriendRequestsUiState(requests = requests)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = FriendRequestsUiState(error = x.message)
      }
    }
  }

  fun acceptRequest(requestId: Long) {
    scope.launch(Dispatchers.IO) {
      try {
        contactManager.acceptFriendRequest(requestId)
        loadRequests()
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(error = x.message)
      }
    }
  }

  fun rejectRequest(requestId: Long) {
    scope.launch(Dispatchers.IO) {
      try {
        contactManager.rejectFriendRequest(requestId)
        loadRequests()
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(error = x.message)
      }
    }
  }
}
