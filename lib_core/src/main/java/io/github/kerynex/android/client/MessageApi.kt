package io.github.kerynex.android.client

import io.github.kerynex.android.core.managers.MAX_DELETE_MESSAGES
import io.github.kerynex.android.core.LocalMessageData
import com.api.v1.DeleteHistoryRequest
import com.api.v1.DeleteMessagesRequest
import com.api.v1.EditMessageRequest
import com.api.v1.GetMessageRequest
import com.api.v1.GetMessageHistoryRequest
import com.api.v1.RecallMessageRequest
import com.api.v1.SendMessageRequest
import com.api.v1.SubmitCardActionRequest
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessagePageData
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.TextEntityData
import io.github.kerynex.android.core.withDetectedLinks
import com.shared.v1.AudioContent
import com.shared.v1.CardContent
import com.shared.v1.FileContent
import com.shared.v1.ImageContent
import com.shared.v1.MarkdownContent
import com.shared.v1.MessageBody
import com.shared.v1.MessageType
import com.shared.v1.TextContent
import com.shared.v1.VideoContent
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MessageApi @Inject constructor(
  private val apiClientFactory: ApiClientFactory,
  private val headers: RpcHeaders
) {
  private val clientMessageIds = AtomicLong(System.currentTimeMillis() shl 20)

  fun nextClientMessageId(): Long = clientMessageIds.incrementAndGet()

  suspend fun getMessages(conversationId: Long, limit: Int = 50, beforeId: Long? = null): List<MessageData> {
    return getMessagePage(conversationId, limit, beforeId).messages
  }

  suspend fun getMessage(conversationId: Long, messageId: Long, session: NotificationSession? = null): MessageData {
    return apiClientFactory.createClients()
      .messages
      .getMessage(
        request = GetMessageRequest.newBuilder()
          .setConversationId(conversationId)
          .setMessageId(messageId)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
      .message
      .toMessageData()
  }

  suspend fun getThreadPage(conversationId: Long, root: Long, before: Long?): MessagePageData {
    val request = com.api.v1.GetThreadHistoryRequest.newBuilder()
      .setConversationId(conversationId)
      .setThreadRootId(root)
      .setLimit(50)
      .apply { before?.let { setBeforeMessageId(it) } }
      .build()
    val page = apiClientFactory.createClients().messages.getThreadHistory(request, headers.current()).requireMessage()
    val messages = page.repliesList.map { it.toMessageData() } +
      listOfNotNull(if (page.hasRoot()) page.root.toMessageData() else null)
    require(messages.all { it.conversationId == "$conversationId" && (it.messageId == root || it.threadRootId == root) })
    return MessagePageData(messages, page.relatedUsersList.map { it.toRelatedContactData() }, page.hasMore)
  }

  suspend fun getMessagePage(
    conversationId: Long,
    limit: Int = 50,
    beforeId: Long? = null,
    afterId: Long? = null
  ): MessagePageData {
    require(null == beforeId || null == afterId)
    val request = GetMessageHistoryRequest.newBuilder()
      .setConversationId(conversationId)
      .setLimit(limit)
      .apply {
        beforeId?.let { this.setBeforeMessageId(it) }
        afterId?.let { this.setAfterMessageId(it) }
      }
      .build()

    val response = apiClientFactory.createClients()
      .messages
      .getMessageHistory(request, headers.current())
      .requireMessage()

    return MessagePageData(
      messages = response.messagesList.map { it.toMessageData() },
      relatedUsers = response.relatedUsersList.map { it.toRelatedContactData() },
      hasMore = response.hasMore
    )
  }

  internal suspend fun sendMessage(message: LocalMessageData): Long =
    apiClientFactory.createClients()
      .messages
      .sendMessage(message.toSendRequest(), headers.current())
      .requireMessage()
      .messageId

  suspend fun editMessage(
    conversationId: Long,
    messageId: Long,
    text: String,
    entities: List<TextEntityData> = emptyList()
  ) {
    apiClientFactory.createClients()
      .messages
      .editMessage(
        request = EditMessageRequest.newBuilder()
          .setConversationId(conversationId)
          .setMessageId(messageId)
          .setNewBody(textBody(text, entities))
          .build(),
        headers = headers.current()
      )
      .requireMessage()
  }

  suspend fun recallMessage(conversationId: Long, messageId: Long, session: NotificationSession) {
    apiClientFactory.createClients()
      .messages
      .recallMessage(
        request = RecallMessageRequest.newBuilder()
          .setConversationId(conversationId)
          .setMessageId(messageId)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun deleteMessages(conversationId: Long, messageIds: List<Long>, session: NotificationSession) {
    require(messageIds.size in 1..MAX_DELETE_MESSAGES && messageIds.all { 0L < it })
    apiClientFactory.createClients()
      .messages
      .deleteMessages(
        request = DeleteMessagesRequest.newBuilder()
          .setConversationId(conversationId)
          .addAllMessageIds(messageIds)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun deleteHistory(conversationId: Long, upToMessageId: Long, session: NotificationSession) {
    apiClientFactory.createClients()
      .messages
      .deleteHistory(
        request = DeleteHistoryRequest.newBuilder()
          .setConversationId(conversationId)
          .setUpToMessageId(upToMessageId)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun submitCardAction(
    conversationId: Long,
    messageId: Long,
    actionData: String,
    verb: String? = null
  ): String {
    val response = apiClientFactory.createClients()
      .messages
      .submitCardAction(
        request = SubmitCardActionRequest.newBuilder()
          .setConversationId(conversationId)
          .setMessageId(messageId)
          .setActionData(actionData)
          .apply {
            verb?.let { this.setVerb(it) }
          }
          .build(),
        headers = headers.current()
      )
      .requireMessage()

    return response.actionId
  }
}

// Retries serialize the stored envelope just like a first attempt, regardless of attachment type.
internal fun LocalMessageData.toSendRequest(): SendMessageRequest {
  val body = when (val value = content) {
    is MessageContent.Text     -> textBody(value.text, value.entities)
    is MessageContent.Image    -> imageBody(value)
    is MessageContent.File     -> fileBody(value)
    is MessageContent.Audio    -> audioBody(value.fileId, value.durationMs, value.sizeBytes)
    is MessageContent.Video    -> videoBody(value.fileId, value.width, value.height, value.durationMs, value.thumbnailFileId, value.sizeBytes)
    is MessageContent.Markdown -> markdownBody(value.text)
    is MessageContent.Card     -> cardBody(value.json, value.fallbackText)
    else                       -> throw IllegalArgumentException("Unsupported local message content: ${content.javaClass.simpleName}")
  }
  return SendMessageRequest.newBuilder()
    .setClientMessageId(clientMessageId)
    .setConversationId(conversationId.toLong())
    .setBody(body)
    .apply {
      this@toSendRequest.replyToMessageId?.let { this.setReplyToMessageId(it) }
    }
    .build()
}

internal fun textBody(text: String, entities: List<TextEntityData> = emptyList()): MessageBody =
  MessageBody.newBuilder()
    .setType(MessageType.MESSAGE_TYPE_TEXT)
    .setText(
      TextContent.newBuilder()
        .setText(text)
        .addAllEntities(withDetectedLinks(text, entities)
          .map { it.toProto() })
    )
    .build()

internal fun imageBody(image: MessageContent.Image): MessageBody =
  MessageBody.newBuilder()
    .setType(MessageType.MESSAGE_TYPE_IMAGE)
    .setImage(
      ImageContent.newBuilder()
        .setFileId(image.fileId)
        .setWidth(image.width)
        .setHeight(image.height)
        .setSizeBytes(image.sizeBytes)
        .setFormat(image.format)
        .setThumbnailFileId(image.thumbnailFileId)
    )
    .build()

internal fun fileBody(file: MessageContent.File): MessageBody =
  MessageBody.newBuilder()
    .setType(MessageType.MESSAGE_TYPE_FILE)
    .setFile(
      FileContent.newBuilder()
        .setFileId(file.fileId)
        .setFilename(file.name)
        .setSizeBytes(file.size)
        .setMimeType(file.mimeType)
    )
    .build()

private fun audioBody(fileId: String, durationMs: Int, sizeBytes: Long): MessageBody =
  MessageBody.newBuilder()
    .setType(MessageType.MESSAGE_TYPE_AUDIO)
    .setAudio(
      AudioContent.newBuilder()
        .setFileId(fileId)
        .setDurationMs(durationMs)
        .setSizeBytes(sizeBytes)
    )
    .build()

private fun videoBody(
  fileId: String,
  width: Int,
  height: Int,
  durationMs: Int,
  thumbnailFileId: String,
  sizeBytes: Long
): MessageBody =
  MessageBody.newBuilder()
    .setType(MessageType.MESSAGE_TYPE_VIDEO)
    .setVideo(
      VideoContent.newBuilder()
        .setFileId(fileId)
        .setWidth(width)
        .setHeight(height)
        .setDurationMs(durationMs)
        .setThumbnailFileId(thumbnailFileId)
        .setSizeBytes(sizeBytes)
    )
    .build()

private fun markdownBody(rawMarkdown: String): MessageBody =
  MessageBody.newBuilder()
    .setType(MessageType.MESSAGE_TYPE_MARKDOWN)
    .setMarkdown(MarkdownContent.newBuilder()
      .setRawMarkdown(rawMarkdown))
    .build()

private fun cardBody(cardJson: String, fallbackText: String): MessageBody =
  MessageBody.newBuilder()
    .setType(MessageType.MESSAGE_TYPE_CARD)
    .setCard(
      CardContent.newBuilder()
        .setCardJson(cardJson)
        .setFallbackText(fallbackText)
    )
    .build()
