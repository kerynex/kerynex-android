package io.github.kerynex.android.core.managers

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.client.MessageApi
import io.github.kerynex.android.core.TextEntityData
import io.github.kerynex.android.core.withDetectedLinks
import io.github.kerynex.android.core.LocalMessageData
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessageSendState
import io.github.kerynex.android.core.MessagePageData
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.local.LocalDataStore
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

const val MAX_DELETE_MESSAGES = 200

@Singleton
class MessageManager @Inject constructor(
  private val messageApi: MessageApi,
  private val localDataStore: LocalDataStore,
  private val secureStorage: SecureStorage
) {
  fun observeChatTimeline(conversationId: String, oldestId: Long?) =
    localDataStore.observeChatTimeline(conversationId, oldestId)

  fun observeMessageWindow(conversationId: String, oldestId: Long): Flow<List<MessageData>> =
    localDataStore.observeMessageWindow(conversationId, oldestId)

  fun observeMessages(conversationId: String, limit: Int = 50): Flow<List<MessageData>> =
    localDataStore.observeMessages(conversationId, limit)

  fun observeLocalMessages(conversationId: String): Flow<List<LocalMessageData>> =
    localDataStore.observeLocalMessages(conversationId)

  suspend fun getMessages(conversationId: String, limit: Int = 50, beforeId: Long? = null): List<MessageData> {
    val convId = conversationId.toLongOrNull() ?: return emptyList()
    val cached = localDataStore.listMessages(convId, limit, beforeId)
    if (cached.isNotEmpty()) return cached

    return fetchMessagePage(conversationId, limit, beforeId).messages
  }

  fun getCachedMessages(conversationId: String, limit: Int = 50, beforeId: Long? = null): List<MessageData> =
    conversationId.toLongOrNull()
      ?.let { localDataStore.listMessages(it, limit, beforeId) }
      .orEmpty()

  fun observeThread(id: String, root: Long, oldest: Long?) = localDataStore.observeThread(id, root, oldest)

  suspend fun fetchThreadPage(id: String, root: Long, before: Long? = null): MessagePageData {
    val session = io.github.kerynex.android.core.NotificationSession.current(secureStorage)
      ?: throw kotlinx.coroutines.CancellationException("No active account")
    val conversation = id.toLong()
    val version = localDataStore.historyVersion(conversation)
    val page = messageApi.getThreadPage(conversation, root, before)
    currentCoroutineContext().ensureActive()
    synchronized(secureStorage) {
      if (!session.matches(secureStorage)) throw kotlinx.coroutines.CancellationException("Account changed")
      if (!localDataStore.acceptHistory(conversation, version, page.messages, page.relatedUsers)) {
        return MessagePageData(emptyList(), emptyList(), hasMore = false)
      }
    }
    return page
  }

  suspend fun fetchMessagePage(
    conversationId: String,
    limit: Int = 50,
    beforeId: Long? = null,
    afterId: Long? = null
  ): MessagePageData {
    val convId = conversationId.toLongOrNull()
      ?: return MessagePageData(emptyList(), emptyList(), hasMore = false)
    val version = localDataStore.historyVersion(convId)
    val page = messageApi.getMessagePage(convId, limit, beforeId, afterId)
    currentCoroutineContext()
      .ensureActive()
    return if (localDataStore.acceptHistory(convId, version, page.messages, page.relatedUsers)) {
      page
    } else {
      MessagePageData(emptyList(), emptyList(), hasMore = false)
    }
  }

  suspend fun fetchMessage(conversation: Long, message: Long): MessageData {
    val version = localDataStore.historyVersion(conversation)
    val item = messageApi.getMessage(conversation, message)
    currentCoroutineContext()
      .ensureActive()
    require(item.conversationId == conversation.toString() && message == item.messageId)
    check(localDataStore.acceptHistory(conversation, version, listOf(item)))
    return item
  }

  suspend fun recoverIncompleteStreams(conversationId: Long): Int {
    val session = io.github.kerynex.android.core.NotificationSession.current(secureStorage) ?: return 0
    return io.github.kerynex.android.client.recoverStreams(messageApi, localDataStore, secureStorage, session, conversationId)
  }

  fun getLocalMessages(conversationId: String): List<LocalMessageData> {
    val convId = conversationId.toLongOrNull() ?: return emptyList()
    return localDataStore.listLocalMessages(convId)
  }

  fun currentUserId(): Int = secureStorage.getUserId()

  fun prepareTextMessage(
    conversationId: Long,
    senderId: Int,
    text: String,
    replyToMessageId: Long? = null,
    entities: List<TextEntityData> = emptyList()
  ): LocalMessageData = prepareMessage(
    conversationId,
    senderId,
    MessageContent.Text(text, withDetectedLinks(text, entities)),
    replyToMessageId
  )

  fun enqueueTextMessage(
    conversationId: Long,
    text: String,
    replyToMessageId: Long? = null,
    entities: List<TextEntityData> = emptyList()
  ): LocalMessageData =
    prepareTextMessage(conversationId, currentUserId(), text, replyToMessageId, entities)
      .also(localDataStore::upsertLocalMessage)

  fun enqueueImageMessage(conversationId: Long, fileId: String, width: Int, height: Int): LocalMessageData {
    return enqueueMessage(conversationId, MessageContent.Image(fileId, width, height))
  }

  fun enqueueFileMessage(
    conversationId: Long,
    fileId: String,
    name: String,
    size: Long,
    mimeType: String = ""
  ): LocalMessageData {
    return enqueueMessage(conversationId, MessageContent.File(fileId, name, size, mimeType))
  }

  fun enqueueAudioMessage(
    conversationId: Long,
    fileId: String,
    durationMs: Int,
    sizeBytes: Long = 0
  ): LocalMessageData {
    return enqueueMessage(conversationId, MessageContent.Audio(fileId, durationMs, sizeBytes))
  }

  fun enqueueVideoMessage(
    conversationId: Long,
    fileId: String,
    width: Int,
    height: Int,
    durationMs: Int,
    thumbnailFileId: String = "",
    sizeBytes: Long = 0
  ): LocalMessageData {
    return enqueueMessage(
      conversationId,
      MessageContent.Video(fileId, durationMs, width, height, thumbnailFileId, sizeBytes)
    )
  }

  fun enqueueMarkdownMessage(conversationId: Long, rawMarkdown: String): LocalMessageData {
    return enqueueMessage(conversationId, MessageContent.Markdown(rawMarkdown))
  }

  fun enqueueCardMessage(conversationId: Long, cardJson: String, fallbackText: String): LocalMessageData {
    return enqueueMessage(conversationId, MessageContent.Card(cardJson, fallbackText))
  }

  fun prepareMessage(
    conversationId: Long,
    senderId: Int,
    content: MessageContent,
    replyToMessageId: Long? = null
  ) = LocalMessageData(
    clientMessageId = messageApi.nextClientMessageId(),
    conversationId = conversationId.toString(),
    serverMessageId = null,
    senderId = senderId,
    content = content,
    replyToMessageId = replyToMessageId,
    createdAt = System.currentTimeMillis(),
    sendState = MessageSendState.SENDING
  )

  private fun enqueueMessage(
    conversationId: Long,
    content: MessageContent,
    replyToMessageId: Long? = null
  ): LocalMessageData =
    prepareMessage(conversationId, currentUserId(), content, replyToMessageId)
      .also(localDataStore::upsertLocalMessage)

  suspend fun sendQueuedTextMessage(message: LocalMessageData): Long {
    require(message.content is MessageContent.Text) {
      "Only text local messages can be sent with sendQueuedTextMessage"
    }
    return sendQueuedMessage(message)
  }

  suspend fun sendQueuedMessage(message: LocalMessageData): Long {
    return try {
      val id = messageApi.sendMessage(message)
      localDataStore.markLocalMessageSent(message.clientMessageId, id)
      id
    } catch (x: Throwable) {
      if (x is kotlinx.coroutines.CancellationException) {
        throw x
      }
      localDataStore.markLocalMessageFailed(message.clientMessageId)
      throw x
    }
  }

  fun needsDelivery(clientMessageId: Long): Boolean {
    val message = localDataStore.getLocalMessage(clientMessageId) ?: return false
    return MessageSendState.SENT != message.sendState
  }

  suspend fun retryLocalMessage(clientMessageId: Long): Long {
    val message = localDataStore.getLocalMessage(clientMessageId)
      ?: throw IllegalArgumentException("Local message not found")
    if (message.sendState == MessageSendState.SENT && message.serverMessageId != null) return message.serverMessageId
    localDataStore.markLocalMessageSending(clientMessageId)
    return sendQueuedMessage(message)
  }

  suspend fun retryTextMessage(clientMessageId: Long): Long {
    val message = localDataStore.getLocalMessage(clientMessageId)
      ?: throw IllegalArgumentException("Local message not found")
    require(message.content is MessageContent.Text) {
      "Only text local messages can be retried"
    }
    return retryLocalMessage(clientMessageId)
  }

  fun markLocalMessageFailed(clientMessageId: Long) = localDataStore.markLocalMessageFailed(clientMessageId)

  fun markLocalMessageSending(clientMessageId: Long) {
    localDataStore.markLocalMessageSending(clientMessageId)
  }

  suspend fun sendMessage(conversationId: Long, text: String): Long {
    return sendQueuedMessage(enqueueTextMessage(conversationId, text))
  }

  suspend fun sendReplyMessage(conversationId: Long, text: String, replyToMessageId: Long): Long =
    sendQueuedMessage(enqueueTextMessage(conversationId, text, replyToMessageId))

  suspend fun sendImageMessage(conversationId: Long, fileId: String, width: Int, height: Int): Long {
    return sendQueuedMessage(enqueueImageMessage(conversationId, fileId, width, height))
  }

  suspend fun sendFileMessage(conversationId: Long, fileId: String, name: String, size: Long): Long {
    return sendQueuedMessage(enqueueFileMessage(conversationId, fileId, name, size))
  }

  suspend fun sendAudioMessage(conversationId: Long, fileId: String, durationMs: Int): Long {
    return sendQueuedMessage(enqueueAudioMessage(conversationId, fileId, durationMs))
  }

  suspend fun sendVideoMessage(conversationId: Long, fileId: String, width: Int, height: Int, durationMs: Int): Long {
    return sendQueuedMessage(enqueueVideoMessage(conversationId, fileId, width, height, durationMs))
  }

  suspend fun sendMarkdownMessage(conversationId: Long, rawMarkdown: String): Long {
    return sendQueuedMessage(enqueueMarkdownMessage(conversationId, rawMarkdown))
  }

  suspend fun sendCardMessage(conversationId: Long, cardJson: String, fallbackText: String): Long {
    return sendQueuedMessage(enqueueCardMessage(conversationId, cardJson, fallbackText))
  }

  suspend fun editMessage(
    conversationId: Long,
    messageId: Long,
    text: String,
    entities: List<TextEntityData> = emptyList()
  ) {
    val resolved = withDetectedLinks(text, entities)
    messageApi.editMessage(conversationId, messageId, text, resolved)
    localDataStore.editMessage(conversationId, messageId, text, resolved)
  }

  suspend fun recallMessage(
    conversationId: Long,
    messageId: Long,
    session: NotificationSession = checkNotNull(NotificationSession.current(secureStorage))
  ) {
    messageApi.recallMessage(conversationId, messageId, session)
    currentCoroutineContext().ensureActive()
    synchronized(secureStorage) {
      check(session.matches(secureStorage))
      localDataStore.recallMessage(conversationId, messageId)
    }
  }

  suspend fun deleteMessages(
    conversationId: Long,
    messageIds: List<Long>,
    session: NotificationSession? = null
  ) {
    if (messageIds.isEmpty()) {
      return
    }
    val owner = session ?: checkNotNull(NotificationSession.current(secureStorage))
    val unique = messageIds.distinct()
    messageApi.deleteMessages(conversationId, unique, owner)
    currentCoroutineContext()
      .ensureActive()
    synchronized(secureStorage) {
      check(owner.matches(secureStorage))
      localDataStore.deleteMessages(conversationId, unique)
    }
  }

  suspend fun deleteHistory(conversationId: Long, upToMessageId: Long, session: NotificationSession) {
    require(0L < upToMessageId)
    messageApi.deleteHistory(conversationId, upToMessageId, session)
    currentCoroutineContext()
      .ensureActive()
    synchronized(secureStorage) {
      check(session.matches(secureStorage))
      localDataStore.deleteHistory(conversationId, upToMessageId)
    }
  }

  suspend fun submitCardAction(
    conversationId: Long,
    messageId: Long,
    actionData: String,
    verb: String? = null
  ): String = messageApi.submitCardAction(conversationId, messageId, actionData, verb)
}
