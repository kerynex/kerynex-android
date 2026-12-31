package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.LocalMessageData
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessageSendState
import io.github.kerynex.android.core.previewText

data class ChatReplyPreview(
  val messageId: Long,
  val senderId: Int,
  val senderNickname: String,
  val text: String
)

private fun clientKey(conversationId: String, senderId: Int, clientId: Long) =
  "client:$conversationId:$senderId:$clientId"

private fun LocalMessageData.clientKey() = clientKey(conversationId, senderId, clientMessageId)

private fun MessageData.clientKey() = clientKey(conversationId, senderId, clientMessageId)

sealed interface ChatMessageItem {
  val stableId: String
  val senderId: Int
  val content: MessageContent
  val createdAt: Long
  val edited: Boolean
  val recalled: Boolean
  val replyToMessageId: Long?
  val replyPreview: ChatReplyPreview?
  val sendState: MessageSendState?

  data class Remote(
    val data: MessageData,
    override val replyPreview: ChatReplyPreview? = null
  ) : ChatMessageItem {
    override val stableId: String = if (0L < data.clientMessageId) {
      data.clientKey()
    } else {
      "remote:${data.conversationId}:${data.messageId}"
    }
    override val senderId: Int = data.senderId
    override val content: MessageContent = data.content
    override val createdAt: Long = data.createdAt
    override val edited: Boolean = data.edited && !data.recalled
    override val recalled: Boolean = data.recalled
    override val replyToMessageId: Long? = data.replyToMessageId
    override val sendState: MessageSendState? = null
  }

  data class Local(
    val data: LocalMessageData,
    override val replyPreview: ChatReplyPreview? = null
  ) : ChatMessageItem {
    override val stableId: String = data.clientKey()
    override val senderId: Int = data.senderId
    override val content: MessageContent = data.content
    override val createdAt: Long = data.createdAt
    override val edited: Boolean = false
    override val recalled: Boolean = false
    override val replyToMessageId: Long? = data.replyToMessageId
    override val sendState: MessageSendState = data.sendState
  }
}

object ChatMessageMerger {
  fun merge(
    remoteMessages: List<MessageData>,
    localMessages: List<LocalMessageData>
  ): List<ChatMessageItem> {
    val uniqueMessages = remoteMessages.distinctBy { it.conversationId to it.messageId }
    val remoteIds = uniqueMessages.mapTo(mutableSetOf()) { it.conversationId to it.messageId }
    val confirmed = uniqueMessages.mapNotNullTo(mutableSetOf()) { message ->
      message.takeIf { 0L < it.clientMessageId }
        ?.clientKey()
    }
    val recalled = uniqueMessages.filter { it.recalled }.mapTo(hashSetOf()) { it.messageId }
    val replyPreviewByMessageId = uniqueMessages.filterNot { it.recalled }.associate { message ->
      message.messageId to ChatReplyPreview(
        messageId = message.messageId,
        senderId = message.senderId,
        senderNickname = "",
        text = message.content.previewText()
      )
    }
    val visibleLocal = localMessages.filter { local ->
      val serverId = local.serverMessageId
      if (null != serverId) {
        (local.conversationId to serverId) !in remoteIds
      } else {
        local.clientKey() !in confirmed
      }
    }
    val remoteItems = uniqueMessages.map { message ->
      val persistedReplyPreview = message.replyContext?.takeIf { it.messageId !in recalled && it.contentPreview.isNotBlank() }?.let { replyContext ->
        ChatReplyPreview(
          messageId = replyContext.messageId,
          senderId = replyContext.senderId,
          senderNickname = replyContext.senderNickname,
          text = replyContext.contentPreview
        )
      }
      ChatMessageItem.Remote(
        data = message,
        replyPreview = persistedReplyPreview
          ?: message.replyToMessageId?.let { replyPreviewByMessageId[it] }
      )
    }
    val localItems = visibleLocal.map { local ->
      ChatMessageItem.Local(
        data = local,
        replyPreview = local.replyToMessageId?.let { replyPreviewByMessageId[it] }
      )
    }
    return (remoteItems + localItems)
      .sortedWith(
        compareByDescending<ChatMessageItem> { it.createdAt }
          .thenByDescending { item ->
            when (item) {
              is ChatMessageItem.Remote -> item.data.messageId
              is ChatMessageItem.Local  -> item.data.clientMessageId
            }
          }
      )
  }
}

object ChatMessageIndex {
  fun remoteIndexOf(messages: List<ChatMessageItem>, messageId: Long): Int {
    return messages.indexOfFirst { message ->
      message is ChatMessageItem.Remote && message.data.messageId == messageId
    }
  }
}
