package io.github.kerynex.android.modules.search

import io.github.kerynex.android.R
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AccountType
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.MessageSearchResultData
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.core.managers.RecentChat
import io.github.kerynex.android.core.managers.SearchManager
import io.github.kerynex.android.widgets.businessErrorResource
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MESSAGE_PAGE_SIZE = 30

internal enum class SearchAdd { REQUEST, SENDING, SENT, HIDDEN }

data class SearchUiState(
  val query: String = "",
  val recent: List<RecentChat> = emptyList(),
  val contactIds: Set<Int> = emptySet(),
  val userResults: List<ContactData> = emptyList(),
  val adding: Set<Int> = emptySet(),
  val requested: Set<Int> = emptySet(),
  val messageResults: List<MessageSearchResultData> = emptyList(),
  val isLoading: Boolean = false,
  val error: String? = null,
  val hasMoreMessages: Boolean = false,
  val usersOnly: Boolean = false
) {
  internal val showRecent: Boolean
    get() = !usersOnly && query.isBlank()

  // Older servers may include agents in a response filtered to ordinary users.
  internal val visibleUsers: List<ContactData>
    get() = if (usersOnly) {
      userResults.filter(::accepts)
    } else {
      emptyList()
    }

  internal fun accepts(user: ContactData) = usersOnly && AccountType.ACCOUNT_TYPE_USER == user.accountType
}

internal fun SearchUiState.actionFor(result: ContactData): SearchAdd {
  val id = result.userId
  return when {
    !accepts(result) || id in contactIds -> SearchAdd.HIDDEN
    id in adding                         -> SearchAdd.SENDING
    id in requested                      -> SearchAdd.SENT
    else                                 -> SearchAdd.REQUEST
  }
}

class SearchPresenter @Inject constructor(
  private val searchManager: SearchManager,
  private val contactManager: ContactManager
) : Presenter() {

  private val _uiState = MutableStateFlow(SearchUiState())
  val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()
  private val notices = Channel<Int>(Channel.BUFFERED)
  internal val contactNotices = notices.receiveAsFlow()

  private var searchJob: Job? = null

  private val session = scope.async(Dispatchers.IO) { searchManager.session() }
  private var historyJob: Job? = null

  internal fun start(usersOnly: Boolean) {
    _uiState.value = SearchUiState(usersOnly = usersOnly)
    if (!usersOnly) {
      refreshHistory()
    }
  }

  fun remember(id: String, user: ContactData? = null) {
    val conversation = id.toLongOrNull() ?: return
    refreshHistory { searchManager.rememberChat(it, conversation, user) }
  }

  fun clearRecent() {
    _uiState.value = _uiState.value.copy(recent = emptyList())
    refreshHistory { searchManager.clearRecentChats(it) }
  }

  private fun refreshHistory(change: (NotificationSession) -> Unit = {}) {
    if (_uiState.value.usersOnly) {
      return
    }
    val previous = historyJob
    historyJob = scope.launch {
      previous?.join()
      try {
        val owner = session.await() ?: return@launch
        val recent = withContext(Dispatchers.IO) {
          change(owner)
          searchManager.recentChats(owner)
        }
        if (historyJob == coroutineContext[Job]) {
          _uiState.value = _uiState.value.copy(recent = recent)
        }
      } catch (x: Throwable) {
        ensureActive()
        // History is optional. A cache error must leave the search field usable.
      }
    }
  }

  fun updateQuery(query: String) = search(query, debounce = true)

  fun retrySearch() {
    val state = uiState.value
    if (null != state.error && !state.isLoading && state.query.isNotBlank()) {
      search(state.query, debounce = false)
    }
  }

  private fun search(query: String, debounce: Boolean) {
    searchJob?.cancel()
    _uiState.value = _uiState.value.copy(
      query = query,
      userResults = emptyList(),
      messageResults = emptyList(),
      isLoading = query.isNotBlank(),
      error = null,
      hasMoreMessages = false
    )
    if (query.isNotBlank()) {
      fetch(query.trim(), debounce, 0)
    }
  }

  fun loadMoreMessages() {
    val state = _uiState.value
    if (!state.usersOnly && state.hasMoreMessages && !state.isLoading && state.query.isNotBlank()) {
      _uiState.value = state.copy(isLoading = true, error = null)
      fetch(state.query.trim(), false, state.messageResults.size)
    }
  }

  private fun fetch(query: String, debounce: Boolean, offset: Int) {
    // Publish on the main dispatcher so a cancelled lookup cannot overwrite the next query.
    searchJob = scope.launch {
      if (debounce) {
        delay(300.milliseconds)
      }
      try {
        if (_uiState.value.usersOnly) {
          val (results, contacts) = withContext(Dispatchers.IO) {
            val owner = checkNotNull(session.await())
            val accounts = contactManager.searchUsers(query, type = AccountType.ACCOUNT_TYPE_USER, session = owner)
            val contactIds: Set<Int> = if (accounts.none { AccountType.ACCOUNT_TYPE_USER == it.accountType }) {
              emptySet()
            } else {
              contactManager.getContacts(owner)
                .mapTo(mutableSetOf()) { it.userId }
            }
            accounts to contactIds
          }
          _uiState.value = _uiState.value.copy(contactIds = contacts, userResults = results, isLoading = false)
        } else {
          val results = withContext(Dispatchers.IO) {
            searchManager.searchMessages(query = query, limit = MESSAGE_PAGE_SIZE, offset = offset)
          }
          val state = _uiState.value
          _uiState.value = state.copy(
            messageResults = state.messageResults + results,
            isLoading = false,
            hasMoreMessages = MESSAGE_PAGE_SIZE == results.size
          )
        }
      } catch (x: Throwable) {
        ensureActive()
        _uiState.value = _uiState.value.copy(error = x.javaClass.simpleName, isLoading = false)
      }
    }
  }

  internal fun add(result: ContactData, message: String = "") {
    val current = _uiState.value
    if (result !in current.userResults || SearchAdd.REQUEST != current.actionFor(result)) {
      return
    }
    val id = result.userId
    _uiState.value = current.copy(adding = current.adding + id)
    scope.launch {
      try {
        val owner = checkNotNull(session.await())
        withContext(Dispatchers.IO) {
          contactManager.sendFriendRequest(id, message, owner)
        }
        val state = _uiState.value
        _uiState.value = state.copy(requested = state.requested + id)
        notices.send(R.string.search_friend_request_sent)
      } catch (x: Throwable) {
        ensureActive()
        notices.send(x.businessErrorResource() ?: R.string.request_error)
      } finally {
        _uiState.value = _uiState.value.copy(adding = _uiState.value.adding - id)
      }
    }
  }
}
