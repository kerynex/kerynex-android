package io.github.kerynex.android.modules.friends

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Ignore is local to one service, account and request, including after a restart.
internal class IgnoredRequests(context: Context, server: String, owner: Int) {
  private val prefs = context.getSharedPreferences("ignored_requests", Context.MODE_PRIVATE)
  private val key = "$server#$owner"
  private val lock = Mutex()
  val ids = MutableStateFlow(prefs.getStringSet(key, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet())

  suspend fun add(id: Long) = lock.withLock {
    val next = ids.value + id
    check(prefs.edit().putStringSet(key, next.map { it.toString() }.toSet()).commit())
    ids.value = next
  }
}

internal data class FriendRequestState(
  val items: List<PendingFriendRequest> = emptyList(),
  val phase: DirectoryPhase = DirectoryPhase.LOADING,
  val answering: Set<Long> = emptySet()
)

class FriendRequestsPresenter @Inject constructor(
  private val contactManager: ContactManager,
  appEventBus: AppEventBus,
  @ApplicationContext context: Context,
  storage: SecureStorage
) : Presenter() {
  private val directory = DirectoryRefresh(scope, appEventBus, storage)
  private val failures = Channel<Int>(Channel.CONFLATED)
  internal val decisionFailures = failures.receiveAsFlow()
  private val answering = MutableStateFlow(emptySet<Long>())
  private val ignored = scope.async(Dispatchers.IO) {
    IgnoredRequests(context, storage.getApiBaseURL().orEmpty(), storage.getUserId())
  }
  private val refreshes = directory.refreshes(directory.peopleUpdates) { session ->
    // Follow the exclusive cursor to count the entire inbox, even while folded.
    var before: Long? = null
    do {
      before = contactManager.fetchPendingPage(session, before)
    } while (before != null)
  }

  internal val uiState = combine(
    contactManager.observePendingInbox(), refreshes, flow { emitAll(ignored.await().ids) }, answering
  ) { requests, phase, hidden, busy ->
    FriendRequestState(requests.filterNot { it.request.requestId in hidden }, phase, busy)
  }

  fun loadRequests() = directory.refreshContacts()

  fun ignoreRequest(id: Long) {
    if (id in answering.value) return
    answering.value += id
    scope.launch {
      try {
        val result = directory.execute { ignored.await().add(id) }
        if (result != DirectoryPhase.READY) failures.send(R.string.request_error)
      } finally {
        answering.value -= id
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
