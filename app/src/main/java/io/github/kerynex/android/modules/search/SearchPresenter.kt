package io.github.kerynex.android.modules.search

import io.github.kerynex.android.R
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AccountType
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.ConversationData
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

enum class SearchTab { MESSAGES, USERS }

internal enum class SearchAdd { REQUEST, DIRECT, SENDING, SENT, HIDDEN }

data class SearchUiState(
  val query: String = "",
  val activeTab: SearchTab = SearchTab.MESSAGES,
  val recent: List<RecentChat> = emptyList(),
  val conversations: List<ConversationData> = emptyList(),
  val contactIds: Set<Int> = emptySet(),
  val userResults: List<ContactData> = emptyList(),
  val adding: Set<Int> = emptySet(),
  val requested: Set<Int> = emptySet(),
  val messageResults: List<MessageSearchResultData> = emptyList(),
  val isLoading: Boolean = false,
  val error: String? = null,
  val hasMoreMessages: Boolean = true,
  val usersOnly: Boolean = false
) {
  internal val accountFilter: AccountType
    get() = if (usersOnly) {
      AccountType.ACCOUNT_TYPE_USER
    } else {
      AccountType.ACCOUNT_TYPE_UNSPECIFIED
    }

  // Older servers may return mixed account types even when the request specifies people.
  internal val visibleUsers: List<ContactData>
    get() = if (usersOnly) {
      userResults.filter(::accepts)
    } else {
      userResults
    }

  internal fun accepts(user: ContactData) = !usersOnly || AccountType.ACCOUNT_TYPE_USER == user.accountType
}

internal fun SearchUiState.actionFor(result: ContactData): SearchAdd {
  if (!accepts(result)) {
    return SearchAdd.HIDDEN
  }
  val id = result.userId
  return when {
    id in contactIds                                     -> SearchAdd.HIDDEN
    id in adding                                         -> SearchAdd.SENDING
    id in requested                                      -> SearchAdd.SENT
    AccountType.ACCOUNT_TYPE_AGENT == result.accountType -> SearchAdd.DIRECT
    AccountType.ACCOUNT_TYPE_USER == result.accountType  -> SearchAdd.REQUEST
    else                                                 -> SearchAdd.HIDDEN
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
    if (usersOnly) {
      _uiState.value = SearchUiState(activeTab = SearchTab.USERS, usersOnly = true, hasMoreMessages = false)
    } else {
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

  fun updateQuery(query: String) = search(query, _uiState.value.activeTab, true)

  fun retrySearch() {
    val state = uiState.value
    if (null != state.error && !state.isLoading && state.query.isNotBlank()) {
      search(state.query, state.activeTab, false)
    }
  }

  fun switchTab(tab: SearchTab) {
    val state = _uiState.value
    if (!state.usersOnly && tab != state.activeTab) {
      search(state.query, tab, false)
    }
  }

  private fun search(query: String, tab: SearchTab, debounce: Boolean) {
    searchJob?.cancel()
    _uiState.value = _uiState.value.copy(
      query = query,
      activeTab = tab,
      conversations = emptyList(),
      userResults = emptyList(),
      messageResults = emptyList(),
      isLoading = query.isNotBlank(),
      error = null,
      hasMoreMessages = false
    )
    if (query.isNotBlank()) {
      fetch(query.trim(), tab, debounce, 0)
    }
  }

  fun loadMoreMessages() {
    val state = _uiState.value
    if (SearchTab.MESSAGES == state.activeTab && state.hasMoreMessages && !state.isLoading && state.query.isNotBlank()) {
      _uiState.value = state.copy(isLoading = true, error = null)
      fetch(state.query.trim(), state.activeTab, false, state.messageResults.size)
    }
  }

  private fun fetch(query: String, tab: SearchTab, debounce: Boolean, offset: Int) {
    // Return to the main dispatcher before publishing. A cancelled local lookup must
    // never put an old query back after the user clears the field or changes tabs.
    searchJob = scope.launch {
      if (debounce) {
        delay(300.milliseconds)
      }
      try {
        when (tab) {
          SearchTab.MESSAGES -> {
            val (chats, results) = withContext(Dispatchers.IO) {
              val chats = if (0 == offset) {
                searchManager.searchConversations(query)
              } else {
                null
              }
              chats to searchManager.searchMessages(query = query, offset = offset)
            }
            val state = _uiState.value
            _uiState.value = state.copy(
              conversations = chats ?: state.conversations,
              messageResults = state.messageResults + results,
              isLoading = false,
              hasMoreMessages = 30 == results.size
            )
          }
          SearchTab.USERS    -> {
            val criteria = _uiState.value
            val (results, contacts) = withContext(Dispatchers.IO) {
              val owner = checkNotNull(session.await())
              val accounts = contactManager.searchUsers(query, type = criteria.accountFilter, session = owner)
              val contactIds: Set<Int> = if (accounts.none(criteria::accepts)) {
                emptySet()
              } else {
                contactManager.getContacts(owner)
                  .mapTo(mutableSetOf()) { it.userId }
              }
              accounts to contactIds
            }
            _uiState.value = _uiState.value.copy(contactIds = contacts, userResults = results, isLoading = false)
          }
        }
      } catch (x: Throwable) {
        ensureActive()
        _uiState.value = _uiState.value.copy(error = x.javaClass.simpleName, isLoading = false)
      }
    }
  }

  internal fun add(result: ContactData, message: String = "") {
    val current = _uiState.value
    val action = current.actionFor(result)
    if (result !in current.userResults || (SearchAdd.REQUEST != action && SearchAdd.DIRECT != action)) {
      return
    }
    val id = result.userId
    _uiState.value = current.copy(adding = current.adding + id)
    scope.launch {
      try {
        val owner = checkNotNull(session.await())
        withContext(Dispatchers.IO) {
          if (SearchAdd.DIRECT == action) {
            contactManager.addContact(id, owner)
          } else {
            contactManager.sendFriendRequest(id, message, owner)
          }
        }
        val state = _uiState.value
        if (SearchAdd.DIRECT == action) {
          _uiState.value = state.copy(contactIds = state.contactIds + id)
          notices.send(R.string.search_agent_added)
        } else {
          _uiState.value = state.copy(requested = state.requested + id)
          notices.send(R.string.search_friend_request_sent)
        }
      } catch (x: Throwable) {
        ensureActive()
        notices.send(x.businessErrorResource() ?: R.string.request_error)
      } finally {
        _uiState.value = _uiState.value.copy(adding = _uiState.value.adding - id)
      }
    }
  }
}
