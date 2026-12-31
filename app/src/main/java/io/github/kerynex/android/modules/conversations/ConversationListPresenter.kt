package io.github.kerynex.android.modules.conversations

import android.util.Log
import io.github.kerynex.android.R
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.widgets.businessErrorResource
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.receiveAsFlow
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.ConnectionStatus
import io.github.kerynex.android.core.ConversationData
import io.github.kerynex.android.core.KerynexError
import io.github.kerynex.android.data.repository.ConversationRepository
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ConversationListUiState(
  val hasMore: Boolean = false,
  val isLoadingMore: Boolean = false,
  val loadMoreFailed: Boolean = false,
  val conversations: List<ConversationData> = emptyList(),
  val isLoading: Boolean = true,
  val isSyncing: Boolean = false,
  val isPullRefreshing: Boolean = false,
  val hasCompletedInitialLoad: Boolean = false,
  val error: String? = null
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ConversationListPresenter @Inject constructor(
  private val conversationRepository: ConversationRepository,
  private val storage: SecureStorage,
  private val appEventBus: AppEventBus
) : Presenter() {

  private val session = scope.async(Dispatchers.IO) { NotificationSession.current(storage) }
  private val removing = mutableSetOf<Long>()
  private val failures = Channel<Int>(Channel.CONFLATED)
  internal val deleteFailures = failures.receiveAsFlow()

  internal fun deleteConversation(id: String, clearMessages: Boolean) {
    val conversation = id.toLongOrNull() ?: return
    if (!removing.add(conversation)) {
      return
    }
    scope.launch {
      try {
        withContext(Dispatchers.IO) {
          val owner = session.await() ?: return@withContext
          if (owner.matches(storage)) {
            conversationRepository.delete(conversation, clearMessages, owner)
          }
        }
      } catch (x: Throwable) {
        ensureActive()
        if (!x.requiresRelogin()) {
          failures.trySend(x.businessErrorResource() ?: R.string.request_error)
        }
      } finally {
        removing.remove(conversation)
      }
    }
  }

  private val _uiState = MutableStateFlow(ConversationListUiState())
  val uiState: StateFlow<ConversationListUiState> = _uiState.asStateFlow()
  private var loadJob: Job? = null
  private var scheduledRefreshJob: Job? = null
  private var pendingRemoteRefresh = false
  private var pendingPullRefresh = false
  private val visibleLimit = MutableStateFlow(50)
  private var remoteHasMore = true
  private var cachedHasMore = false
  private var nextBeforeTime: Long? = null
  private var firstPageLoaded = false

  init {
    observeCache()
    loadConversations(forceRemote = true)
    observeUpdates()
  }

  private fun observeCache() {
    visibleLimit.flatMapLatest { conversationRepository.observeConversations(it + 1) }
      .onEach { conversations ->
        cachedHasMore = conversations.size > visibleLimit.value
        Log.i("ConversationList", "Observed cached conversations: count=${conversations.size}")
        _uiState.value = _uiState.value.copy(
          conversations = conversations.take(visibleLimit.value),
          hasMore = cachedHasMore || remoteHasMore,
          isLoading = conversations.isEmpty() && _uiState.value.isLoading,
          hasCompletedInitialLoad = conversations.isNotEmpty() ||
            _uiState.value.hasCompletedInitialLoad
        )
      }
      .launchIn(scope)
  }

  private fun observeUpdates() {
    appEventBus.conversationsUpdated()
      .onEach { scheduleRemoteRefresh() }
      .launchIn(scope)
    appEventBus.messagesUpdated()
      .onEach { scheduleRemoteRefresh() }
      .launchIn(scope)
    appEventBus.contactsUpdated()
      .onEach { scheduleRemoteRefresh() }
      .launchIn(scope)
    appEventBus.connectionStatus
      .onEach { status ->
        if (ConnectionStatus.CONNECTED == status) {
          scheduleRemoteRefresh()
        }
      }
      .launchIn(scope)
    appEventBus.coldStartCompleted()
      .onEach { scheduleRemoteRefresh() }
      .launchIn(scope)
  }

  private fun loadConversations(
    forceRemote: Boolean = false,
    showPullIndicator: Boolean = false
  ) {
    if (loadJob?.isActive == true) {
      pendingRemoteRefresh = pendingRemoteRefresh || forceRemote
      if (showPullIndicator) {
        pendingPullRefresh = true
        _uiState.value = _uiState.value.copy(isPullRefreshing = true)
      }
      return
    }

    loadJob = scope.launch {
      val currentState = _uiState.value
      val isInitialLoad = currentState.conversations.isEmpty() &&
        !currentState.hasCompletedInitialLoad
      _uiState.value = currentState.copy(
        isLoading = isInitialLoad,
        isSyncing = forceRemote,
        isPullRefreshing = showPullIndicator,
        error = null
      )
      try {
        val page = withContext(Dispatchers.IO) { conversationRepository.fetchPage() }
        if (!firstPageLoaded) {
          nextBeforeTime = page.conversations.minOfOrNull { it.lastMessageTime }
          remoteHasMore = page.hasMore && null != nextBeforeTime
          firstPageLoaded = true
        }
        _uiState.value = _uiState.value.copy(
          hasMore = cachedHasMore || remoteHasMore,
          isLoading = _uiState.value.conversations.isEmpty() && page.conversations.isNotEmpty(),
          isSyncing = false,
          isPullRefreshing = false,
          hasCompletedInitialLoad = true,
          error = null
        )
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        if (x.requiresRelogin()) {
          return@launch
        }
        Log.w("ConversationList", "Conversation refresh failed", x)
        _uiState.value = _uiState.value.copy(
          isLoading = false,
          isSyncing = false,
          isPullRefreshing = false,
          hasCompletedInitialLoad = true,
          error = x.javaClass.simpleName
        )
      } finally {
        val shouldRefreshAgain = pendingRemoteRefresh
        val showPendingPullIndicator = pendingPullRefresh
        pendingRemoteRefresh = false
        pendingPullRefresh = false
        loadJob = null
        if (shouldRefreshAgain) {
          loadConversations(
            forceRemote = true,
            showPullIndicator = showPendingPullIndicator
          )
        }
      }
    }
  }

  fun refresh() {
    loadConversations(forceRemote = true, showPullIndicator = true)
  }

  fun loadMore() {
    if (loadJob?.isActive == true || _uiState.value.isLoadingMore) {
      return
    }
    visibleLimit.value += 50
    if (!remoteHasMore) {
      return
    }
    if (!firstPageLoaded) {
      refresh()
      return
    }
    _uiState.value = _uiState.value.copy(isLoadingMore = true, loadMoreFailed = false)
    loadJob = scope.launch {
      try {
        val cursor = nextBeforeTime
        val page = withContext(Dispatchers.IO) { conversationRepository.fetchPage(beforeTime = cursor) }
        val next = page.conversations.minOfOrNull { it.lastMessageTime }
        remoteHasMore = page.hasMore && null != next && (null == cursor || next < cursor)
        if (null != next) {
          nextBeforeTime = next
        }
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        if (!x.requiresRelogin()) {
          _uiState.value = _uiState.value.copy(loadMoreFailed = true)
        }
      } finally {
        _uiState.value = _uiState.value.copy(isLoadingMore = false, hasMore = cachedHasMore || remoteHasMore)
        loadJob = null
        if (pendingRemoteRefresh) {
          pendingRemoteRefresh = false
          loadConversations(forceRemote = true, showPullIndicator = pendingPullRefresh)
          pendingPullRefresh = false
        }
      }
    }
  }

  private fun scheduleRemoteRefresh() {
    scheduledRefreshJob?.cancel()
    scheduledRefreshJob = scope.launch {
      delay(300.milliseconds)
      loadConversations(forceRemote = true)
    }
  }

  private fun Throwable.requiresRelogin(): Boolean {
    if (this !is Exception) {
      return false
    }
    if (!KerynexError.requiresRelogin(this)) {
      return false
    }
    appEventBus.emitForceLogout(message ?: "session_expired")
    return true
  }
}
