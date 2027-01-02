package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.managers.MAX_DELETE_MESSAGES
import io.github.kerynex.android.R
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import android.util.LruCache
import androidx.core.content.FileProvider
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.modules.chat.recording.RecordPolicy
import io.github.kerynex.android.modules.chat.recording.RecordingDraft
import io.github.kerynex.android.core.ConversationType
import io.github.kerynex.android.core.MediaFileData
import io.github.kerynex.android.core.MediaPurpose
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AgentInfoData
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.LocalMessageData
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessagePageData
import io.github.kerynex.android.core.MessageSendScheduler
import io.github.kerynex.android.core.SyncManager
import io.github.kerynex.android.core.TextEntityData
import io.github.kerynex.android.core.managers.AgentManager
import io.github.kerynex.android.core.managers.ConversationManager
import io.github.kerynex.android.core.managers.GroupManager
import io.github.kerynex.android.core.managers.MediaManager
import io.github.kerynex.android.core.managers.SearchManager
import io.github.kerynex.android.core.managers.MessageManager
import io.github.kerynex.android.core.managers.UserManager
import io.github.kerynex.android.data.repository.MessageRepository
import io.github.kerynex.android.local.*
import io.github.kerynex.android.widgets.displayName
import io.github.kerynex.android.widgets.businessErrorResource
import java.io.ByteArrayOutputStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// Reuse only local file addresses, scoped to the same login, server, account and chat.
private val thumbnailSources = LruCache<Pair<String, String>, String>(128)

// A new direct chat can be opened before the first conversation snapshot exists.
internal fun directPeerId(conversationId: Long, owner: Int): Int? {
  if (0 >= owner || Int.MAX_VALUE.toLong() >= conversationId) {
    return null
  }
  val high = (conversationId ushr 32).toInt()
  val low = conversationId.toInt()
  if (0 >= low || high < low) {
    return null
  }
  return when (owner) {
    high -> low
    low  -> high
    else -> null
  }
}

data class ChatUiState(
  val agentInfo: AgentInfoData? = null,
  val agentToolsLoadFailed: Boolean = false,
  val isLoadingAgentTools: Boolean = false,
  val mentionCandidates: List<MentionCandidate> = emptyList(),
  val isLoadingMentions: Boolean = false,
  val mentionsLoadFailed: Boolean = false,
  val messages: List<ChatMessageItem> = emptyList(),
  val currentUserId: Int = 0,
  val conversationTitle: String = "",
  val conversationPeerId: Int = 0,
  val conversationAvatarURL: String? = null,
  val isGroupConversation: Boolean = false,
  val senderNames: Map<Int, String> = emptyMap(),
  val senderAvatarURLs: Map<Int, String> = emptyMap(),
  val isLoading: Boolean = true,
  val isRefreshing: Boolean = false,
  val hasCompletedInitialLoad: Boolean = false,
  val isLoadingMore: Boolean = false,
  val hasMore: Boolean = true,
  val uploadSources: Map<Long, String> = emptyMap(),
  val isLocatingMessage: Boolean = false,
  val scrollToMessageId: Long? = null,
  val pendingMessageActionId: Long? = null,
  val mediaURLs: Map<String, String> = emptyMap(),
  val error: String? = null
)

// A lookup can finish before the expanded database window is emitted, or just before a deletion.
internal suspend fun StateFlow<ChatUiState>.awaitScrollTarget(
  requested: Long,
  resolved: Long?,
  restoring: Boolean,
  timeout: Duration = 2.seconds
): Long? {
  if (null == resolved || !restoring && resolved != requested) {
    return null
  }
  if (0 <= ChatMessageIndex.remoteIndexOf(value.messages, resolved)) {
    return resolved
  }
  return withTimeoutOrNull(timeout) {
    first { 0 <= ChatMessageIndex.remoteIndexOf(it.messages, resolved) }
    resolved
  }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChatPresenter @dagger.assisted.AssistedInject constructor(
  activity: io.github.kerynex.android.client.ActivityApi,
  private val positions: ReadingPositions,
  private val storage: SecureStorage,
  private val workspace: io.github.kerynex.android.client.WorkspaceApi,
  private val conversationManager: ConversationManager,
  private val messageManager: MessageManager,
  private val mediaManager: MediaManager,
  private val searchManager: SearchManager,
  private val userManager: UserManager,
  private val groupManager: GroupManager,
  private val agentManager: AgentManager,
  private val messageRepository: MessageRepository,
  private val messageSendScheduler: MessageSendScheduler,
  private val syncManager: SyncManager,
  private val appEventBus: AppEventBus,
  @ApplicationContext private val context: Context,
  @dagger.assisted.Assisted val conversationId: String,
  @dagger.assisted.Assisted val threadRoot: Long?
) : Presenter() {
  @dagger.assisted.AssistedFactory
  interface Factory {
    fun create(conversationId: String, threadRoot: Long? = null): ChatPresenter
  }

  internal val removals = appEventBus.liveRemovals
  internal val signals = ChatActivitySignals(activity, conversationId.toLong(), threadRoot ?: 0L, scope)
  val groupExited = appEventBus.watchGroupExit(scope, conversationId.toLongOrNull())
  private var visible = false
  private var entryReported = false
  private val entry = scope.async(Dispatchers.IO) {
    if (threadRoot != null) null else conversationId.toLongOrNull()?.let { conversationManager.getCachedConversation(it) }
  }
  private var key: String? = null
  private var saved: ReadingPosition? = null
  private var nextNewer: Long? = null
  private var loadingNewer = false

  internal suspend fun draft() = withContext(Dispatchers.IO) {
    if (threadRoot != null) return@withContext "" to emptyList<TextEntityData>()
    syncManager.getDraft(conversationId) to syncManager.getDraftEntities(conversationId)
  }

  internal suspend fun restore(): ReadingPosition? {
    if (threadRoot != null) return null
    val id = positions.key(conversationId)
    key = id
    saved = runCatching { positions.read(id) }
      .getOrNull()
    val previous = entry.await()
    return saved ?: previous?.lastReadMessageId
      ?.takeIf { it > 0 && it < previous.lastMessageId }
      ?.let { ReadingPosition(it, 0) }
  }

  internal fun remember(position: ReadingPosition?) {
    val owner = key ?: return
    if (position != saved) {
      saved = position
      positions.save(owner, position)
    }
  }

  // The group directory can open a chat before the conversation snapshot has arrived.
  private val groupId = conversationId.toLongOrNull()
    ?.takeIf { it in 1L..Int.MAX_VALUE.toLong() }
    ?.toInt()
  private val outbox = ChatOutbox()
  private val _uiState = MutableStateFlow(ChatUiState(conversationPeerId = groupId ?: 0, isGroupConversation = null != groupId))
  private val senders = ChatSenders(scope, context, storage, userManager, _uiState)
  val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()
  internal val render = ChatRenderFlows(uiState)
  private val currentSelection = MutableStateFlow(ChatSelection())
  internal val selection = currentSelection.asStateFlow()
  private val selectionFeedback = Channel<String>(Channel.CONFLATED)
  internal val selectionNotices = selectionFeedback.receiveAsFlow()
  private val mentionDialogs = Channel<ContactData>(Channel.CONFLATED)
  internal val mentionedUsers = mentionDialogs.receiveAsFlow()
  private var historyRefreshJob: Job? = null
  private var pendingHistoryRefresh = false
  private var markReadJob: Job? = null
  private var mentionedUserJob: Job? = null
  private var revealJob: Job? = null
  private val oldestVisibleMessageId = MutableStateFlow<Long?>(null)

  private fun expandMessageWindow(messages: List<MessageData>) {
    val oldest = messages.filter { it.messageId != threadRoot }.minOfOrNull { it.messageId } ?: return
    oldestVisibleMessageId.value = minOf(oldestVisibleMessageId.value ?: oldest, oldest)
  }

  fun loadAgentTools() {
    val state = _uiState.value
    if (state.isGroupConversation || 0 >= state.conversationPeerId || state.isLoadingAgentTools) {
      return
    }
    _uiState.update { it.copy(isLoadingAgentTools = true, agentToolsLoadFailed = false) }
    scope.launch {
      try {
        val cached = withContext(Dispatchers.IO) { agentManager.getCachedAgentInfo(state.conversationPeerId) }
        _uiState.update { it.copy(agentInfo = cached) }
        val agent = withContext(Dispatchers.IO) {
          val accountType = userManager.getAccountType(state.conversationPeerId)
            ?: error("Account type unavailable")
          if (accountType == io.github.kerynex.android.core.AccountType.ACCOUNT_TYPE_AGENT) {
            agentManager.fetchAgentInfo(state.conversationPeerId)
              ?: error("Agent information unavailable")
          } else null
        }
        _uiState.update { it.copy(agentInfo = agent, isLoadingAgentTools = false) }
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.update { it.copy(isLoadingAgentTools = false, agentToolsLoadFailed = true) }
      }
    }
  }

  init {
    observeUpdates()
    loadConversation()
    loadMessages()
    appEventBus.coldStartCompleted()
      .onEach { loadMessages() }
      .launchIn(scope)
  }

  fun visible() {
    signals.visible()
    visible = true
    if (threadRoot == null) scope.launch { signals.entry(entry.await()?.lastMessageId ?: 0) }
    if (threadRoot != null) return
    syncManager.activeConversationId = conversationId
    if (!entryReported) {
      entryReported = true
      scope.launch(Dispatchers.IO) {
        entry.await()?.let(conversationManager::readOnEntry)
      }
    }
    scheduleMarkRead(_uiState.value.messages.filterIsInstance<ChatMessageItem.Remote>().map { it.data })
  }

  fun hidden() {
    signals.hidden()
    visible = false
    if (threadRoot != null) return
    if (syncManager.activeConversationId == conversationId) {
      syncManager.activeConversationId = null
    }
  }

  fun clearSyncedDraft(version: Long) {
    scope.launch(Dispatchers.IO) {
      val owner = historyOwner.await() ?: return@launch
      if (!owner.matches(storage)) return@launch
      runCatching {
        workspace.state(owner, conversationId.toLong(), threadRoot ?: 0,
          io.github.kerynex.android.client.SyncedDraft("", 0, version, false))
      }.onFailure { Log.w("KerynexChat", "Draft clear unavailable") }
    }
  }

  fun saveDraft(text: String, entities: List<TextEntityData> = emptyList()) {
    if (threadRoot == null && !groupExited.value) {
      syncManager.saveDraft(conversationId, text, entities)
    }
  }

  fun loadMentionCandidates() {
    val state = _uiState.value
    if (!state.isGroupConversation || state.isLoadingMentions) {
      return
    }
    _uiState.update { it.copy(isLoadingMentions = true, mentionsLoadFailed = false) }
    scope.launch {
      try {
        val members = kotlinx.coroutines.withContext(Dispatchers.IO) {
          groupManager.fetchGroupMembers(state.conversationPeerId)
        }
        _uiState.update {
          it.copy(
            mentionCandidates = listOf(MentionCandidate(0, context.getString(io.github.kerynex.android.R.string.chat_mention_all), true)) +
              members.filter { it.userId != messageManager.currentUserId() }
                .map {
                  MentionCandidate(it.userId, it.displayName.ifBlank { context.getString(io.github.kerynex.android.R.string.chat_user_fallback, it.userId) })
                },
            isLoadingMentions = false
          )
        }
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.update { it.copy(isLoadingMentions = false, mentionsLoadFailed = true) }
      }
    }
  }

  fun showMentionedUser(userId: Int) {
    mentionedUserJob?.cancel()
    mentionedUserJob = scope.launch {
      try {
        val user = withContext(Dispatchers.IO) {
          userManager.batchGetUserInfo(listOf(userId))
            .firstOrNull()
        } ?: return@launch
        mentionDialogs.send(user)
      } catch (x: Throwable) {
        ensureActive()
      }
    }
  }

  private fun observeUpdates() {
    oldestVisibleMessageId.flatMapLatest { oldest ->
      if (threadRoot == null) messageRepository.observeChatTimeline(conversationId, oldest)
      else messageManager.observeThread(conversationId, threadRoot, oldest)
    }
      .onEach { timeline ->
        val senderId = _uiState.value.currentUserId.takeIf { 0 < it }
          ?: withContext(Dispatchers.IO) { messageManager.currentUserId() }
        val remoteMessages = timeline.remote
        val cachedSenders = senders.prepare(remoteMessages, senderId)
        if (threadRoot == null) expandMessageWindow(remoteMessages)
        val merged = outbox.accept(timeline)
        currentSelection.update { it.retainAvailable(merged) }
        _uiState.update { current ->
          senders.withCached(current, cachedSenders)
            .copy(
              messages = merged,
              currentUserId = senderId,
              isLoading = if (merged.isNotEmpty()) false else current.isLoading,
              hasCompletedInitialLoad = merged.isNotEmpty() || current.hasCompletedInitialLoad
            )
        }
        scheduleMarkRead(remoteMessages)
      }
      .launchIn(scope)
  }

  private fun loadMessages() {
    if (historyRefreshJob?.isActive ?: false) {
      pendingHistoryRefresh = true
      return
    }

    historyRefreshJob = scope.launch(Dispatchers.IO) {
      val startedAt = SystemClock.elapsedRealtime()
      val hasCachedMessages = _uiState.value.messages.isNotEmpty()
      _uiState.update { current ->
        current.copy(
          isLoading = !hasCachedMessages && (!current.hasCompletedInitialLoad || null != current.error),
          isRefreshing = hasCachedMessages,
          error = null
        )
      }
      try {
        val page = if (threadRoot == null) fetchPage()
        else messageManager.fetchThreadPage(conversationId, threadRoot).also {
          senders.accept(it.relatedUsers)
          expandMessageWindow(it.messages)
        }
        _uiState.update { current ->
          current.copy(
            currentUserId = messageManager.currentUserId(),
            isLoading = false,
            isRefreshing = false,
            hasCompletedInitialLoad = true,
            hasMore = page.hasMore,
            error = null
          )
        }
        val convId = conversationId.toLongOrNull()
        val recoveredStreams = convId?.takeIf { threadRoot == null }?.let { messageManager.recoverIncompleteStreams(it) } ?: 0
        Log.i(
          "KerynexChat",
          "History refreshed: conversation=$conversationId messages=${page.messages.size} " +
            "hasMore=${page.hasMore} recoveredStreams=$recoveredStreams " +
            "durationMs=${SystemClock.elapsedRealtime() - startedAt}"
        )
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        Log.w("KerynexChat", "History refresh failed: conversation=$conversationId", x)
        _uiState.update { current ->
          current.copy(
            isLoading = false,
            isRefreshing = false,
            hasCompletedInitialLoad = true,
            pendingMessageActionId = null,
            error = x.message ?: context.getString(io.github.kerynex.android.R.string.chat_load_failed)
          )
        }
      } finally {
        val shouldRefreshAgain = pendingHistoryRefresh
        pendingHistoryRefresh = false
        historyRefreshJob = null
        if (shouldRefreshAgain) {
          loadMessages()
        }
      }
    }
  }

  fun retryLoad() {
    loadMessages()
  }

  fun clearError() {
    _uiState.update { it.copy(error = null) }
  }

  private fun loadConversation() {
    scope.launch(Dispatchers.IO) {
      val convId = conversationId.toLongOrNull() ?: return@launch
      val owner = messageManager.currentUserId()
      val initialPeer = directPeerId(convId, owner)
      val cached = initialPeer?.let { peer ->
        runCatching { userManager.getCachedPublicProfile(peer) }
          .getOrNull()
      }
      if (null != initialPeer) {
        _uiState.update { state ->
          state.copy(
            currentUserId = owner,
            conversationPeerId = initialPeer,
            conversationTitle = cached?.displayName()
              .orEmpty(),
            conversationAvatarURL = cached?.avatarURL
          )
        }
      }
      val conversation = runCatching { conversationManager.getConversation(convId) }
        .onFailure { Log.w("KerynexChat", "Conversation lookup failed", it) }
        .getOrNull()
      val group = groupId?.let { id ->
        runCatching { groupManager.getGroupInfo(id) }
          .onFailure { Log.w("KerynexChat", "Group lookup failed", it) }
          .getOrNull()
      }
      val peerId = groupId ?: conversation?.peerId?.takeIf { 0 < it } ?: initialPeer ?: return@launch
      val user = if (null == groupId && null == conversation && null == cached) {
        runCatching { userManager.refreshPublicProfile(peerId) }
          .getOrNull()
      } else {
        cached?.takeIf { it.userId == peerId }
      }
      ensureActive()
      val title = group?.name?.takeIf { it.isNotBlank() }
        ?: user?.alias?.takeIf { it.isNotBlank() }
        ?: conversation?.displayName?.takeIf { it.isNotBlank() }
        ?: user?.displayName()
        ?: when {
          null != groupId -> context.getString(
            io.github.kerynex.android.R.string.chat_group_fallback, conversationId.takeLast(6)
          )
          0 < peerId      -> context.getString(
            io.github.kerynex.android.R.string.chat_user_fallback, peerId
          )
          else            -> context.getString(
            io.github.kerynex.android.R.string.chat_conversation_fallback, conversationId.takeLast(6)
          )
        }
      _uiState.update { current ->
        current.copy(
          conversationTitle = title,
          conversationPeerId = peerId,
          conversationAvatarURL = group?.avatarURL ?: user?.avatarURL?.takeIf { it.isNotBlank() } ?: conversation?.avatarURL,
          isGroupConversation = null != groupId
        )
      }
      if (null == groupId && ConversationType.CONVERSATION_TYPE_PRIVATE == conversation?.conversationType) {
        withContext(Dispatchers.Main) { loadAgentTools() }
      }
    }
  }

  private fun scheduleMarkRead(messages: List<MessageData>) {
    if (!visible || threadRoot != null || messages.isEmpty()) return
    signals.entry(messages.maxOf { it.messageId })
    markReadJob?.cancel()
    markReadJob = scope.launch(Dispatchers.IO) {
      val snapshot = entry.await()
      if (messages.any { it.messageId > (snapshot?.lastMessageId ?: 0L) }) {
        runCatching { markCurrentConversationRead(messages) }
      }
    }
  }

  internal fun updateSender(user: ContactData) = senders.update(user)

  private suspend fun fetchPage(limit: Int = 50, beforeId: Long? = null, afterId: Long? = null): MessagePageData {
    val page = messageManager.fetchMessagePage(conversationId, limit, beforeId, afterId)
    senders.accept(page.relatedUsers)
    return page
  }

  private suspend fun markCurrentConversationRead(messages: List<MessageData>) {
    val convId = conversationId.toLongOrNull() ?: return
    val conversation = conversationManager.getCachedConversation(convId)
    val latestMessageId = maxOf(
      conversation?.lastMessageId ?: 0L,
      messages.maxOfOrNull { it.messageId } ?: 0L
    )
    if (0L >= latestMessageId || latestMessageId <= (conversation?.lastReadMessageId ?: 0L)) {
      return
    }
    conversationManager.markAsRead(convId, latestMessageId)
  }

  internal fun canReplyTo(id: Long?): Boolean {
    if (threadRoot == null) return true
    val target = id ?: threadRoot
    return _uiState.value.messages.any { it is ChatMessageItem.Remote && it.data.messageId == target && !it.recalled }
  }

  fun sendMessage(text: String, replyToMessageId: Long? = null, entities: List<TextEntityData> = emptyList()) {
    if (text.isBlank()) {
      return
    }
    val id = conversationId.toLongOrNull() ?: return
    val sender = _uiState.value.currentUserId.takeIf { 0 < it } ?: messageManager.currentUserId()
    val markdown = markdownInput(text, replyToMessageId, entities.isNotEmpty())
    val message = if (markdown != null) {
      messageManager.prepareMessage(id, sender, MessageContent.Markdown(markdown), threadRoot)
    } else {
      messageManager.prepareTextMessage(id, sender, text, replyToMessageId ?: threadRoot, entities)
    }
    sendPrepared(message, newMessage = true)
  }

  private fun stage(message: LocalMessageData, newMessage: Boolean, source: String? = null) {
    if (newMessage) {
      revealJob?.cancel()
    }
    val items = outbox.stage(message)
    _uiState.update {
      val sources = when {
        null != source                              -> it.uploadSources + (message.clientMessageId to source)
        message.clientMessageId in it.uploadSources -> it.uploadSources - message.clientMessageId
        else                                        -> it.uploadSources
      }
      it.copy(
        messages = items,
        currentUserId = message.senderId,
        isLoading = false,
        uploadSources = sources,
        isLocatingMessage = !newMessage && it.isLocatingMessage,
        scrollToMessageId = if (newMessage) null else it.scrollToMessageId,
        error = null
      )
    }
  }

  private fun sendPrepared(message: LocalMessageData, newMessage: Boolean = false) {
    stage(message, newMessage)
    val saved = messageSendScheduler.persistAndEnqueue(message)
    scope.launch {
      try {
        saved.await()
      } catch (x: Throwable) {
        if (x is CancellationException) {
          throw x
        }
        val failed = outbox.failed(message.clientMessageId) ?: return@launch
        _uiState.update { it.copy(messages = failed, error = context.getString(io.github.kerynex.android.R.string.request_error)) }
      }
    }
  }

  fun retryMessage(clientMessageId: Long) {
    val pending = outbox.retry(clientMessageId)
    if (null != pending) {
      sendPrepared(pending)
      return
    }
    scope.launch(Dispatchers.IO) {
      try {
        messageManager.markLocalMessageSending(clientMessageId)
        messageSendScheduler.enqueue(clientMessageId)
      } catch (x: Throwable) {
        if (x is CancellationException) {
          throw x
        }
        messageManager.markLocalMessageFailed(clientMessageId)
      }
    }
  }

  fun submitCardAction(messageId: Long, actionType: String, actionData: String) {
    val convId = conversationId.toLongOrNull() ?: return
    scope.launch(Dispatchers.IO) {
      runCatching {
        messageManager.submitCardAction(
          conversationId = convId,
          messageId = messageId,
          actionData = actionData,
          verb = actionType
        )
      }
        .onFailure { error ->
          _uiState.update { it.copy(error = error.message) }
        }
    }
  }

  fun editMessage(messageId: Long, text: String, entities: List<TextEntityData> = emptyList()) {
    if (text.isBlank()) {
      return
    }
    scope.launch(Dispatchers.IO) {
      val convId = conversationId.toLongOrNull() ?: return@launch
      _uiState.update { it.copy(pendingMessageActionId = messageId, error = null) }
      runCatching {
        messageManager.editMessage(convId, messageId, text, entities)
      }
        .onSuccess {
          _uiState.update { it.copy(pendingMessageActionId = null) }
          loadMessages()
        }
        .onFailure { error ->
        _uiState.update { it.copy(pendingMessageActionId = null, error = error.message) }
      }
    }
  }

  fun recallMessage(messageId: Long) {
    scope.launch(Dispatchers.IO) {
      val convId = conversationId.toLongOrNull() ?: return@launch
      _uiState.update { it.copy(pendingMessageActionId = messageId, error = null) }
      runCatching {
        val owner = checkNotNull(historyOwner.await())
        messageManager.recallMessage(convId, messageId, owner)
        appEventBus.removed(owner.owner, convId, listOf(messageId))
      }
        .onSuccess {
          _uiState.update { it.copy(pendingMessageActionId = null) }
          loadMessages()
        }
        .onFailure { error ->
        _uiState.update { it.copy(pendingMessageActionId = null, error = error.message) }
      }
    }
  }

  internal fun toggleSelection(id: Long): Boolean {
    val before = selection.value
    val state = uiState.value
    if (before.deleting || clearing || null != state.pendingMessageActionId || state.messages.none { it.selectableId == id }) {
      return id in before.ids
    }
    val next = before.toggle(id)
    if (next === before) {
      selectionFeedback.trySend(context.getString(R.string.chat_selection_limit, MAX_DELETE_MESSAGES))
    }
    currentSelection.value = next
    return id in next.ids
  }

  internal fun dismissSelection() {
    // The RPC may still be running. Let Back exit the mode without issuing a duplicate request.
    currentSelection.value = ChatSelection(deleting = selection.value.deleting)
  }

  internal fun deleteSelected(confirmed: Set<Long>) {
    if (confirmed.isEmpty() || selection.value.ids != confirmed) {
      return
    }
    removeMessages(confirmed)
  }

  fun deleteMessage(messageId: Long) {
    if (!selection.value.active && uiState.value.messages.any { it.selectableId == messageId }) {
      removeMessages(setOf(messageId))
    }
  }

  private fun removeMessages(ids: Set<Long>) {
    val before = selection.value
    if (before.deleting || clearing || null != uiState.value.pendingMessageActionId) {
      return
    }
    currentSelection.value = before.copy(deleting = true)
    if (!before.active) {
      _uiState.update { it.copy(pendingMessageActionId = ids.single(), error = null) }
    }
    scope.launch {
      try {
        withContext(Dispatchers.IO) {
          val owner = checkNotNull(historyOwner.await())
          messageManager.deleteMessages(conversationId.toLong(), ids.toList(), owner)
          appEventBus.removed(owner.owner, conversationId.toLong(), ids.toList())
        }
        currentSelection.value = ChatSelection()
        loadMessages()
      } catch (x: Throwable) {
        ensureActive()
        currentSelection.value = if (selection.value.active) before.retainAvailable(uiState.value.messages) else ChatSelection()
        selectionFeedback.trySend(context.getString(x.businessErrorResource() ?: R.string.request_error))
      } finally {
        if (!before.active) {
          _uiState.update { it.copy(pendingMessageActionId = null) }
        }
      }
    }
  }

  internal suspend fun searchMessages(query: String, limit: Int, offset: Int) = withContext(Dispatchers.IO) {
    val owner = historyOwner.await()
    fun sameSession(): Boolean {
      val current = searchManager.session()
      return current?.owner == owner?.owner && current?.id == owner?.id
    }
    check(sameSession())
    val results = searchManager.searchMessages(query, conversationId, limit, offset)
    check(sameSession())
    results
  }

  fun revealMessage(messageId: Long, restoring: Boolean = false) {
    revealJob?.cancel()
    _uiState.update { it.copy(isLocatingMessage = true, scrollToMessageId = null, error = null) }
    revealJob = scope.launch {
      try {
        val resolved = if (0 <= ChatMessageIndex.remoteIndexOf(_uiState.value.messages, messageId)) {
          messageId
        } else {
          withContext(Dispatchers.IO) { locate(messageId, restoring) }
        }
        val found = uiState.awaitScrollTarget(messageId, resolved, restoring)
        _uiState.update {
          it.copy(
            isLocatingMessage = false,
            scrollToMessageId = found,
            error = if (null != found || restoring) null else context.getString(io.github.kerynex.android.R.string.chat_search_locate_missing)
          )
        }
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.update {
          it.copy(
            isLocatingMessage = false,
            error = if (restoring) null else context.getString(io.github.kerynex.android.R.string.chat_search_locate_failed)
          )
        }
      }
    }
  }

  fun consumeScrollTarget(messageId: Long) {
    _uiState.update {
      if (messageId == it.scrollToMessageId) it.copy(scrollToMessageId = null) else it
    }
  }

  private var clearing = false
  private val historyOwner = scope.async(Dispatchers.IO) { io.github.kerynex.android.core.NotificationSession.current(storage) }

  // Snapshot the upper bound before asking for confirmation so new arrivals survive.
  internal suspend fun historyBoundary() = withContext(Dispatchers.IO) {
    val id = conversationId.toLongOrNull() ?: return@withContext 0L
    maxOf(
      conversationManager.getCachedConversation(id)?.lastMessageId ?: 0L,
      messageManager.getCachedMessages(conversationId, 1)
        .firstOrNull()?.messageId ?: 0L
    )
  }

  internal suspend fun clearHistory(boundary: Long): Int? {
    val owner = historyOwner.await() ?: return null
    if (clearing || 0L >= boundary) {
      return null
    }
    clearing = true
    return try {
      withContext(Dispatchers.IO) { messageManager.deleteHistory(conversationId.toLong(), boundary, owner) }
      remember(null)
      _uiState.update { it.copy(scrollToMessageId = null, hasMore = false) }
      io.github.kerynex.android.R.string.history_cleared
    } catch (x: Throwable) {
      currentCoroutineContext()
        .ensureActive()
      x.businessErrorResource() ?: io.github.kerynex.android.R.string.request_error
    } finally {
      clearing = false
    }
  }

  fun loadMore() {
    val state = _uiState.value
    if (state.isLoading || state.isRefreshing || state.isLoadingMore || !state.hasMore) {
      return
    }
    val oldest = _uiState.value.messages
      .filterIsInstance<ChatMessageItem.Remote>()
      .filter { it.data.messageId != threadRoot }
      .minByOrNull { it.data.messageId }
      ?: return
    _uiState.update { it.copy(isLoadingMore = true) }
    scope.launch {
      try {
        val page = withContext(Dispatchers.IO) {
          if (threadRoot != null) {
            return@withContext messageManager.fetchThreadPage(conversationId, threadRoot, oldest.data.messageId)
          }
          val cached = messageManager.getCachedMessages(conversationId, limit = 51, beforeId = oldest.data.messageId)
          if (cached.isNotEmpty()) {
            io.github.kerynex.android.core.MessagePageData(cached.take(50), emptyList(), true)
          } else {
            fetchPage(beforeId = oldest.data.messageId)
          }
        }
        expandMessageWindow(page.messages)
        _uiState.update {
          it.copy(
            isLoadingMore = false,
            hasMore = page.hasMore,
            error = null
          )
        }
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.update {
          it.copy(
            isLoadingMore = false,
            error = x.message
          )
        }
      }
    }
  }

  suspend fun saveAttachment(fileId: String, size: Long, target: Uri) {
    exportAttachment(context.contentResolver, target) { open ->
      mediaManager.downloadFile(fileId, size, open)
    }
  }

  private val resolving = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

  suspend fun localMedia(fileId: String) = mediaManager.localMedia(fileId)

  internal suspend fun thumbnailSource(fileId: String, refresh: Boolean): String {
    val identity = key?.let { it to fileId } ?: return localMedia(fileId)
    if (refresh) {
      thumbnailSources.remove(identity)
    }
    return thumbnailSources.get(identity) ?: localMedia(fileId)
      .also { thumbnailSources.put(identity, it) }
  }

  fun resolveMediaURL(fileId: String) {
    if (fileId.isBlank() || !resolving.add(fileId)) {
      return
    }
    scope.launch(Dispatchers.IO) {
      try {
        val uri = localMedia(fileId)
        _uiState.update { it.copy(mediaURLs = it.mediaURLs + (fileId to uri)) }
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
      } finally {
        resolving.remove(fileId)
      }
    }
  }

  fun sendVisualMedia(uri: Uri, replyToMessageId: Long? = null) {
    sendMedia(uri, visualOnly = true, replyToMessageId = replyToMessageId)
  }

  fun sendFile(uri: Uri, replyToMessageId: Long? = null) {
    sendMedia(uri, visualOnly = false, replyToMessageId = replyToMessageId)
  }

  fun sendVoiceRecording(recording: VoiceRecording, replyToMessageId: Long? = null) {
    scope.launch {
      try {
        upload(MessageContent.Audio("", recording.durationMs), "", replyToMessageId) {
          val file = mediaManager.uploadStream(
            openInput = recording.file::inputStream,
            fileName = "voice-${System.currentTimeMillis()}.m4a",
            contentType = "audio/mp4",
            size = recording.file.length(),
            purpose = MediaPurpose.MEDIA_PURPOSE_MESSAGE
          )
          MessageContent.Audio(file.fileId, file.durationMs.toInt().takeIf { 0 < it } ?: recording.durationMs, file.size)
        }
      } finally {
        withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { recording.file.delete() }
      }
    }
  }

  internal suspend fun sendRecording(recording: RecordingDraft, storage: SecureStorage, replyToMessageId: Long?): Boolean {
    val preview = if (recording.video) {
      MessageContent.Video("", recording.durationMs)
    } else {
      MessageContent.Audio("", recording.durationMs)
    }
    return upload(preview, recording.file.absolutePath, replyToMessageId) { pending ->
      val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", recording.file)
      uploadMedia(pending, uri, recording.video, recording) {
        check(RecordPolicy.sameSession(recording.owner, storage.notificationSession()))
      }
    }
  }

  private fun sendMedia(uri: Uri, visualOnly: Boolean, replyToMessageId: Long?) {
    scope.launch {
      val preview = if (visualOnly) {
        MessageContent.Image("", 0, 0)
      } else {
        MessageContent.File("", context.getString(io.github.kerynex.android.R.string.media_attachment), 0L)
      }
      upload(preview, uri.toString(), replyToMessageId) { pending -> uploadMedia(pending, uri, visualOnly) }
    }
  }

  // The upload preview belongs only to this chat. Persist the same ID once a real file ID
  // exists, so neither a local path nor an unfinished upload can enter the send worker.
  private suspend fun upload(
    preview: MessageContent,
    source: String,
    replyToMessageId: Long?,
    transfer: suspend (LocalMessageData) -> MessageContent
  ): Boolean {
    val conversation = conversationId.toLongOrNull() ?: return false
    val sender = _uiState.value.currentUserId.takeIf { 0 < it } ?: messageManager.currentUserId()
    if (!canReplyTo(replyToMessageId)) {
      _uiState.update { it.copy(error = context.getString(io.github.kerynex.android.R.string.chat_thread_choose)) }
      return false
    }
    val pending = messageManager.prepareMessage(conversation, sender, preview, replyToMessageId ?: threadRoot)
    stage(pending, newMessage = true, source = source)
    val content = try {
      withContext(Dispatchers.IO) { transfer(pending) }
    } catch (x: Throwable) {
      val remaining = outbox.discard(pending.clientMessageId)
      val error = if (x is CancellationException) null else context.getString(
        io.github.kerynex.android.R.string.media_send_failed,
        context.getString(io.github.kerynex.android.R.string.request_error)
      )
      _uiState.update {
        it.copy(messages = remaining, uploadSources = it.uploadSources - pending.clientMessageId, error = error)
      }
      if (x is CancellationException) {
        throw x
      }
      Log.e("KerynexMedia", "Selected media send failed", x)
      return false
    }
    sendPrepared(pending.copy(content = content))
    return true
  }

  private suspend fun uploadMedia(
    pending: LocalMessageData,
    uri: Uri,
    visualOnly: Boolean,
    recording: RecordingDraft? = null,
    verifySession: () -> Unit = {}
  ): MessageContent {
    verifySession()
    val source = readMediaMetadata(uri)
    val metadata = if (null == recording) {
      source
    } else {
      source.copy(
        contentType = if (recording.video) "video/mp4" else "audio/mp4",
        durationMs = recording.durationMs
      )
    }
    if (visualOnly && !metadata.contentType.startsWith("image/") && !metadata.contentType.startsWith("video/")) {
      throw IllegalArgumentException("Selected item is not an image or video")
    }
    if (null == recording) {
      withContext(Dispatchers.Main.immediate) {
        stage(pending.copy(content = metadata.content()), newMessage = false, source = uri.toString())
      }
    }
    val uploaded = mediaManager.uploadStream(
      openInput = {
        verifySession()
        checkNotNull(context.contentResolver.openInputStream(uri))
      },
      fileName = metadata.fileName,
      contentType = metadata.contentType,
      size = metadata.size,
      purpose = MediaPurpose.MEDIA_PURPOSE_MESSAGE
    )
    Log.i("KerynexMedia", "Selected media uploaded: size=${uploaded.size}")

    val thumbnailFileId = if (
      metadata.contentType.startsWith("video/") && uploaded.thumbnailFileId.isBlank()
    ) {
      runCatching {
        val thumbnail = createVideoThumbnail(uri) ?: return@runCatching ""
        verifySession()
        mediaManager.uploadFile(
          data = thumbnail,
          fileName = "${metadata.fileName.substringBeforeLast('.')}-thumbnail.jpg",
          contentType = "image/jpeg",
          purpose = MediaPurpose.MEDIA_PURPOSE_MESSAGE
        ).fileId
      }
        .onFailure { error ->
          Log.w("KerynexMedia", "Video thumbnail generation failed", error)
        }
        .getOrDefault("")
    } else {
      uploaded.thumbnailFileId
    }

    currentCoroutineContext()
      .ensureActive()
    verifySession()
    return metadata.content(uploaded, thumbnailFileId)
  }

  private fun createVideoThumbnail(uri: Uri): ByteArray? {
    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(context, uri)
      val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        ?: return null
      val largestSide = maxOf(frame.width, frame.height)
      val scaled = if (largestSide > VIDEO_THUMBNAIL_MAX_PX) {
        val scale = VIDEO_THUMBNAIL_MAX_PX.toFloat() / largestSide
        Bitmap.createScaledBitmap(
          frame,
          (frame.width * scale).toInt()
            .coerceAtLeast(1),
          (frame.height * scale).toInt()
            .coerceAtLeast(1),
          true
        )
      } else {
        frame
      }
      try {
        ByteArrayOutputStream()
          .use { output ->
            check(scaled.compress(Bitmap.CompressFormat.JPEG, VIDEO_THUMBNAIL_QUALITY, output)) {
              "Unable to encode the video thumbnail"
            }
            output.toByteArray()
          }
      } finally {
        if (scaled !== frame) {
          scaled.recycle()
        }
        frame.recycle()
      }
    } finally {
      retriever.release()
    }
  }

  private fun readMediaMetadata(uri: Uri): PickedMediaMetadata {
    val resolver = context.contentResolver
    var fileName = uri.lastPathSegment ?: "attachment"
    var size = -1L
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
      ?.use { cursor ->
        if (cursor.moveToFirst()) {
          val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
          if (0 <= nameIndex && !cursor.isNull(nameIndex)) {
            fileName = cursor.getString(nameIndex)
          }
          if (0 <= sizeIndex && !cursor.isNull(sizeIndex)) {
            size = cursor.getLong(sizeIndex)
          }
        }
      }
    if (0 > size) {
      size = resolver.openAssetFileDescriptor(uri, "r")
        ?.use { it.length } ?: -1L
    }
    require(0 <= size) { "Unable to determine selected file size" }

    val contentType = resolver.getType(uri) ?: "application/octet-stream"
    var width = 0
    var height = 0
    var durationMs = 0
    if (contentType.startsWith("image/")) {
      val options = BitmapFactory.Options()
        .apply { this.inJustDecodeBounds = true }
      resolver.openInputStream(uri)
        ?.use { BitmapFactory.decodeStream(it, null, options) }
      width = options.outWidth.coerceAtLeast(0)
      height = options.outHeight.coerceAtLeast(0)
    } else if (contentType.startsWith("video/") || contentType.startsWith("audio/")) {
      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(context, uri)
        durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
          ?.toLongOrNull()
          ?.coerceAtMost(Int.MAX_VALUE.toLong())
          ?.toInt() ?: 0
        width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
          ?.toIntOrNull() ?: 0
        height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
          ?.toIntOrNull() ?: 0
        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
          ?.toIntOrNull() ?: 0
        if (90 == rotation || 270 == rotation) {
          val unrotatedWidth = width
          width = height
          height = unrotatedWidth
        }
      } finally {
        retriever.release()
      }
    }
    return PickedMediaMetadata(fileName, contentType, size, width, height, durationMs)
  }

  // Jump to a distant result directly. A forward cursor fills any gap to the live history.
  private suspend fun locate(id: Long, restoring: Boolean): Long? {
    if (threadRoot != null) {
      historyRefreshJob?.join()
      while (true) {
        val messages = _uiState.value.messages.filterIsInstance<ChatMessageItem.Remote>()
        if (messages.any { it.data.messageId == id }) return id
        val before = oldestVisibleMessageId.value ?: return null
        if (before <= id || !_uiState.value.hasMore) return null
        val page = messageManager.fetchThreadPage(conversationId, threadRoot, before)
        expandMessageWindow(page.messages)
        _uiState.update { it.copy(hasMore = page.hasMore) }
        if (page.messages.any { it.messageId == id }) return id
        if (!page.hasMore || oldestVisibleMessageId.value == before) return null
      }
    }
    val cached = messageManager.getCachedMessages(conversationId, 32, id + 1)
    val hit = cached.firstOrNull()
      ?.takeIf { id == it.messageId }
    if (null != hit) {
      withContext(Dispatchers.Main) {
        expandMessageWindow(cached)
      }
      return id
    }
    val target = withTimeoutOrNull(4.seconds) {
      runCatching { messageManager.fetchMessage(conversationId.toLong(), id) }
        .getOrNull()
    }
    currentCoroutineContext()
      .ensureActive()
    if (null == target && !restoring) {
      return null
    }
    if (null == target && cached.isNotEmpty()) {
      // A removed anchor must not make an offline reader wait for two more RPCs.
      withContext(Dispatchers.Main) { expandMessageWindow(cached) }
      return cached.first().messageId
    }
    val older = withTimeoutOrNull(4.seconds) {
      runCatching { fetchPage(32, beforeId = id) }
        .getOrNull()
    }
    val rows = listOfNotNull(target) + (older?.messages ?: cached)
    currentCoroutineContext()
      .ensureActive()
    val anchor = target ?: rows.firstOrNull()
    val after = anchor?.messageId ?: id
    val around = withTimeoutOrNull(4.seconds) {
      runCatching { fetchPage(afterId = after) }
        .getOrNull()
    }
    val newer = around?.messages.orEmpty()
    val nearest = (listOfNotNull(anchor) + newer).minByOrNull { kotlin.math.abs(it.messageId - id) } ?: return null
    withContext(Dispatchers.Main) {
      nextNewer = newer.maxOfOrNull { it.messageId }
        ?.takeIf { around?.hasMore ?: false }
      expandMessageWindow(rows + newer)
    }
    return nearest.messageId
  }

  internal fun bridgeHistory(lastVisible: Long) {
    val cursor = nextNewer ?: return
    if (loadingNewer || cursor > lastVisible + 12) {
      return
    }
    loadingNewer = true
    scope.launch {
      try {
        val page = withContext(Dispatchers.IO) { fetchPage(afterId = cursor) }
        if (cursor == nextNewer) {
          nextNewer = page.messages.maxOfOrNull { it.messageId }
            ?.takeIf { page.hasMore && it > cursor }
        }
      } catch (x: Throwable) {
        currentCoroutineContext()
          .ensureActive()
        _uiState.update { it.copy(error = x.message) }
      } finally {
        loadingNewer = false
      }
    }
  }
}

internal fun markdownInput(text: String, replyToMessageId: Long?, hasEntities: Boolean): String? {
  if (replyToMessageId != null || hasEntities || !text.startsWith("/md ")) return null
  return text.drop(4).takeIf { it.isNotBlank() }
}

internal data class PickedMediaMetadata(
  val fileName: String,
  val contentType: String,
  val size: Long,
  val width: Int,
  val height: Int,
  val durationMs: Int
) {
  fun content(uploaded: MediaFileData? = null, thumbnail: String = ""): MessageContent {
    val id = uploaded?.fileId.orEmpty()
    val length = uploaded?.size ?: size
    val duration = uploaded?.durationMs?.toInt()?.takeIf { 0 < it } ?: durationMs
    return when {
      contentType.startsWith("image/") -> MessageContent.Image(
        id, uploaded?.width?.takeIf { 0 < it } ?: width,
        uploaded?.height?.takeIf { 0 < it } ?: height, length,
        uploaded?.contentType?.takeIf { it.isNotBlank() } ?: contentType, thumbnail
      )
      contentType.startsWith("audio/") -> MessageContent.Audio(id, duration, length)
      contentType.startsWith("video/") -> MessageContent.Video(
        id, duration, uploaded?.width?.takeIf { 0 < it } ?: width,
        uploaded?.height?.takeIf { 0 < it } ?: height, thumbnail, length
      )
      else                             -> MessageContent.File(
        id, fileName, length, uploaded?.contentType?.takeIf { it.isNotBlank() } ?: contentType
      )
    }
  }
}

private const val VIDEO_THUMBNAIL_MAX_PX = 640
private const val VIDEO_THUMBNAIL_QUALITY = 82
