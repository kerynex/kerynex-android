package io.github.kerynex.android.data.repository

import io.github.kerynex.android.core.LocalMessageData
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessageSearchResultData
import io.github.kerynex.android.core.managers.MessageManager
import io.github.kerynex.android.core.managers.SearchManager
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MessageRepository @Inject constructor(
  private val messageManager: MessageManager,
  private val searchManager: SearchManager
) {
  fun observeChatTimeline(conversationId: String, oldestId: Long?) =
    messageManager.observeChatTimeline(conversationId, oldestId)

  fun observeMessageWindow(conversationId: String, oldestId: Long): Flow<List<MessageData>> =
    messageManager.observeMessageWindow(conversationId, oldestId)

  fun observeMessages(conversationId: String, limit: Int = 50): Flow<List<MessageData>> =
    messageManager.observeMessages(conversationId, limit)

  fun observeLocalMessages(conversationId: String): Flow<List<LocalMessageData>> =
    messageManager.observeLocalMessages(conversationId)

  suspend fun getMessages(conversationId: String, limit: Int = 50, beforeId: Long? = null): List<MessageData> {
    return messageManager.getMessages(conversationId, limit, beforeId)
  }

  suspend fun sendText(conversationId: Long, text: String): Long {
    return messageManager.sendMessage(conversationId, text)
  }

  suspend fun sendImage(conversationId: Long, fileId: String, width: Int, height: Int): Long {
    return messageManager.sendImageMessage(conversationId, fileId, width, height)
  }

  suspend fun sendFile(conversationId: Long, fileId: String, name: String, size: Long): Long {
    return messageManager.sendFileMessage(conversationId, fileId, name, size)
  }

  suspend fun edit(conversationId: Long, messageId: Long, text: String) {
    messageManager.editMessage(conversationId, messageId, text)
  }

  suspend fun recall(conversationId: Long, messageId: Long) {
    messageManager.recallMessage(conversationId, messageId)
  }

  suspend fun delete(conversationId: Long, messageIds: List<Long>) {
    messageManager.deleteMessages(conversationId, messageIds)
  }

  fun search(query: String, conversationId: String? = null, limit: Int = 30, offset: Int = 0): List<MessageSearchResultData> {
    return searchManager.searchMessages(query, conversationId, limit, offset)
  }
}
