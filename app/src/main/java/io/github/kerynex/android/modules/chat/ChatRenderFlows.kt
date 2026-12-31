package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.AgentCommandData
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal data class ChatHeader(
  val peerId: Int,
  val title: String,
  val senderName: String?,
  val avatarURL: String?
)

internal val ChatUiState.header: ChatHeader
  get() {
    val peer = conversationPeerId
    // Group IDs and user IDs occupy separate namespaces and can have the same numeric value.
    if (isGroupConversation) {
      return ChatHeader(peer, conversationTitle, null, conversationAvatarURL)
    }
    val name = if (conversationTitle.isBlank()) senderNames[peer] else null
    val avatar = conversationAvatarURL?.takeIf { it.isNotBlank() } ?: senderAvatarURLs[peer] ?: conversationAvatarURL
    return ChatHeader(peer, conversationTitle, name, avatar)
  }

internal data class ChatSuggestions(
  val isGroupConversation: Boolean,
  val mentionCandidates: List<MentionCandidate>,
  val mentionsLoadFailed: Boolean,
  val commands: List<AgentCommandData>
)

internal val ChatUiState.suggestions: ChatSuggestions
  get() = ChatSuggestions(isGroupConversation, mentionCandidates, mentionsLoadFailed, agentInfo?.commands.orEmpty())

internal enum class ChatStatus { NONE, LOCATING, EMPTY_ERROR, HISTORY_ERROR }

// The timeline and its scroll target must come from the same snapshot, including on resubscription.
internal fun ChatUiState.sameRows(other: ChatUiState): Boolean =
  messages == other.messages && currentUserId == other.currentUserId &&
    isGroupConversation == other.isGroupConversation && pendingMessageActionId == other.pendingMessageActionId &&
    mediaURLs == other.mediaURLs && uploadSources == other.uploadSources &&
    (!isGroupConversation || senderNames == other.senderNames && senderAvatarURLs == other.senderAvatarURLs)

internal class ChatRenderFlows(source: StateFlow<ChatUiState>) {
  val header = source.map { it.header }
    .distinctUntilChanged()
  val tools = source.map { null != it.agentInfo || it.agentToolsLoadFailed }
    .distinctUntilChanged()
  val suggestions = source.map { it.suggestions }
    .distinctUntilChanged()
  val status = source.map {
    when {
      it.isLocatingMessage  -> ChatStatus.LOCATING
      null == it.error      -> ChatStatus.NONE
      it.messages.isEmpty() -> ChatStatus.EMPTY_ERROR
      else                  -> ChatStatus.HISTORY_ERROR
    }
  }
    .distinctUntilChanged()
  val history = source.distinctUntilChanged { before, after ->
    before.isLocatingMessage == after.isLocatingMessage && before.scrollToMessageId == after.scrollToMessageId &&
      (before.isLoading == after.isLoading || before.messages.isNotEmpty()) && before.sameRows(after)
  }
}
