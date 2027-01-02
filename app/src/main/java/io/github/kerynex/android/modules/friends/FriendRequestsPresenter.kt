package io.github.kerynex.android.modules.friends

import io.github.kerynex.android.R
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.PendingFriendRequest
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.modules.contacts.DirectoryPhase
import io.github.kerynex.android.modules.contacts.DirectoryRefresh
import io.github.kerynex.android.widgets.businessErrorResource
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class RequestBatch(
  val next: Long? = null,
  val phase: DirectoryPhase = DirectoryPhase.READY
)

internal data class FriendRequestState(
  val items: List<PendingFriendRequest>,
  val phase: DirectoryPhase,
  val page: RequestBatch,
  val answering: Set<Long>
)

class FriendRequestsPresenter @Inject constructor(
  private val contactManager: ContactManager,
  appEventBus: AppEventBus,
  storage: SecureStorage
) : Presenter() {
  private val directory = DirectoryRefresh(scope, appEventBus, storage)
  private val failures = Channel<Int>(Channel.CONFLATED)
  internal val decisionFailures = failures.receiveAsFlow()
  private val answering = MutableStateFlow(emptySet<Long>())
  private val pagination = Mutex()
  private val page = MutableStateFlow(RequestBatch())
  private val refreshes = directory.refreshes(directory.peopleUpdates) { session ->
    pagination.withLock {
      val next = contactManager.fetchPendingPage(session)
      val shown = page.value.next
      // A new request at the top must not collapse older pages while the user reads them.
      page.value = RequestBatch(if (null != next && null != shown) minOf(next, shown) else next)
    }
  }

  // The inbox and Home badge use the same committed snapshot, including when offline.
  internal val uiState = combine(
    contactManager.observePendingInbox(), refreshes, page, answering
  ) { requests, phase, current, busy ->
    val cursor = current.next
    val visible = if (null == cursor) requests else requests.takeWhile { it.request.createdAt >= cursor }
    FriendRequestState(visible, phase, current, busy)
  }

  fun loadRequests() {
    directory.refreshContacts()
  }

  fun loadMore() {
    val before = page.value.next ?: return
    if (DirectoryPhase.LOADING == page.value.phase) {
      return
    }
    scope.launch {
      pagination.withLock {
        if (before != page.value.next) {
          return@withLock
        }
        page.value = RequestBatch(before, DirectoryPhase.LOADING)
        var next: Long? = null
        val result = directory.execute { session ->
          next = contactManager.fetchPendingPage(session, before)
        }
        page.value = if (DirectoryPhase.READY == result) RequestBatch(next) else RequestBatch(before, result)
      }
    }
  }

  fun acceptRequest(requestId: Long) {
    answer(requestId, accept = true)
  }

  fun rejectRequest(requestId: Long) {
    answer(requestId, accept = false)
  }

  private fun answer(id: Long, accept: Boolean) {
    if (id in answering.value) {
      return
    }
    answering.value += id
    scope.launch {
      try {
        var error = R.string.request_error
        val result = directory.execute { session ->
          try {
            if (accept) {
              contactManager.acceptFriendRequest(id, session)
            } else {
              contactManager.rejectFriendRequest(id, session)
            }
          } catch (x: Throwable) {
            error = x.businessErrorResource() ?: R.string.request_error
            throw x
          }
        }
        if (DirectoryPhase.READY != result) {
          failures.send(error)
          return@launch
        }
        if (accept) {
          // A contact refresh has its own retry path and must never replay a committed decision.
          directory.execute(contactManager::fetchContacts)
        }
      } finally {
        answering.value -= id
      }
    }
  }
}
