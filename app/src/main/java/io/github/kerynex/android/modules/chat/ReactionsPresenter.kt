package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.ReactionConfig
import io.github.kerynex.android.core.Reactor
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.ConnectionStatus
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.managers.ReactionManager
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ReactionOperation(val emoji: String, val present: Boolean)
data class ReactionsUiState(
  val config: ReactionConfig = ReactionConfig.getDefaultInstance(),
  val pending: Map<Long, ReactionOperation> = emptyMap(),
  val picker: MessageData? = null,
  val details: Pair<MessageData, String>? = null,
  val users: List<Reactor> = emptyList(),
  val nextUserId: Int = 0,
  val hasMore: Boolean = false,
  val loading: Boolean = false,
  val error: Boolean = false
)

class ReactionsPresenter @Inject constructor(
  private val manager: ReactionManager,
  events: AppEventBus
) : Presenter() {
  private val mutableState = MutableStateFlow(ReactionsUiState())
  val state = mutableState.asStateFlow()
  init {
    scope.launch {
      // Reading cached messages offline is not a failed user action.
      var initial = true
      events.connectionStatus.first { status ->
        if (!initial && ConnectionStatus.CONNECTED != status) {
          return@first false
        }
        initial = false
        try {
          val config = withContext(Dispatchers.IO) { manager.configuration() }
          mutableState.value = mutableState.value.copy(config = config)
          true
        } catch (x: Throwable) {
          if (x is kotlinx.coroutines.CancellationException) {
            throw x
          }
          false
        }
      }
    }
  }

  fun picker(message: MessageData) { mutableState.value = mutableState.value.copy(picker = message) }
  fun dismiss() { mutableState.value = mutableState.value.copy(picker = null, details = null, error = false) }
  fun toggle(message: MessageData, emoji: String) {
    if (!state.value.config.enabled) {
      return
    }
    if (message.messageId in state.value.pending) {
      return
    }
    val selected = message.reactions?.selectedEmojisList.orEmpty()
    val present = emoji !in selected
    if (present && selected.size >= state.value.config.maxPerUser) {
      mutableState.value = state.value.copy(error = true)
      return
    }
    mutableState.value = state.value.copy(picker = null, pending = state.value.pending + (message.messageId to ReactionOperation(emoji, present)), error = false)
    scope.launch {
      try {
        withContext(Dispatchers.IO) { manager.set(message.conversationId.toLong(), message.messageId, emoji, present) }
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        mutableState.value = state.value.copy(error = true)
      } finally {
        mutableState.value = state.value.copy(pending = state.value.pending - message.messageId)
      }
    }
  }
  fun details(message: MessageData, emoji: String) {
    mutableState.value = state.value.copy(details = message to emoji, users = emptyList(), nextUserId = 0, hasMore = true, loading = false, error = false)
    loadMore()
  }
  fun loadMore() {
    val target = state.value.details ?: return
    if (state.value.loading) {
      return
    }
    val cursor = state.value.nextUserId
    mutableState.value = state.value.copy(loading = true, error = false)
    scope.launch {
      try {
        val page = withContext(Dispatchers.IO) { manager.reactors(target.first.conversationId.toLong(), target.first.messageId, target.second, cursor) }
        if (state.value.details != target) {
          return@launch
        }
        mutableState.value = state.value.copy(users = (state.value.users + page.usersList).distinctBy { it.userId }, nextUserId = page.nextUserId, hasMore = page.hasMore, loading = false)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        if (state.value.details == target) {
          mutableState.value = state.value.copy(loading = false, error = true)
        }
      }
    }
  }
}
