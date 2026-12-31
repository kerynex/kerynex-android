package io.github.kerynex.android.modules.friends

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.modules.contacts.DirectoryPhase
import io.github.kerynex.android.modules.contacts.DirectoryRefresh
import io.github.kerynex.android.modules.contacts.DirectoryState
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class FriendRequestsPresenter @Inject constructor(
  private val contactManager: ContactManager,
  appEventBus: AppEventBus,
  storage: SecureStorage
) : Presenter() {
  private val directory = DirectoryRefresh(scope, appEventBus, storage)
  private val failures = Channel<Unit>(Channel.CONFLATED)
  internal val decisionFailures = failures.receiveAsFlow()
  private val answering = mutableSetOf<Long>()

  // The inbox and the Home badge read the same committed requests, even if a refresh fails.
  internal val uiState = combine(
    contactManager.observePendingRequests(),
    directory.refreshes(directory.peopleUpdates, contactManager::refreshPendingRequests)
  ) { requests, phase -> DirectoryState(requests, phase) }

  fun loadRequests() {
    directory.refreshContacts()
  }

  fun acceptRequest(requestId: Long) {
    answer(requestId, accept = true)
  }

  fun rejectRequest(requestId: Long) {
    answer(requestId, accept = false)
  }

  private fun answer(id: Long, accept: Boolean) {
    if (!answering.add(id)) {
      return
    }
    scope.launch {
      try {
        val result = directory.execute { session ->
          if (accept) {
            contactManager.acceptFriendRequest(id, session)
          } else {
            contactManager.rejectFriendRequest(id, session)
          }
        }
        if (DirectoryPhase.READY != result) {
          failures.send(Unit)
          return@launch
        }
        loadRequests()
        if (accept) {
          // A contact refresh has its own retry path and must never replay a committed decision.
          directory.execute(contactManager::fetchContacts)
        }
      } finally {
        answering.remove(id)
      }
    }
  }
}
