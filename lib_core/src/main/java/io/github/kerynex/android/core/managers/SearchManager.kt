package io.github.kerynex.android.core.managers

import io.github.kerynex.android.client.ContactApi
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.ConversationData
import io.github.kerynex.android.core.MessageSearchResultData
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.local.LocalDataStore
import javax.inject.Inject
import javax.inject.Singleton

data class RecentChat(val id: String, val chat: ConversationData?, val user: ContactData?)

@Singleton
class SearchManager @Inject constructor(
  private val contactApi: ContactApi,
  private val localDataStore: LocalDataStore,
  private val storage: SecureStorage
) {
  fun session() = NotificationSession.current(storage)

  fun searchConversations(query: String) = localDataStore.searchConversations(query)

  fun recentChats(session: NotificationSession): List<RecentChat> {
    val ids = synchronized(storage) {
      if (!session.matches(storage)) {
        return emptyList()
      }
      storage.recentSearchChats
    }
    return ids.mapNotNull { id ->
      val chat = localDataStore.getConversation(id)
      // A user can be opened before the first message creates an inbox row.
      val peer = when (session.owner) {
        id.toInt()              -> (id ushr 32).toInt()
        (id ushr 32).toInt()    -> id.toInt()
        else                    -> 0
      }
      val user = if (null == chat && 0 < peer) localDataStore.getPublicProfile(peer) else null
      if (null == chat && null == user) null else RecentChat(id.toString(), chat, user)
    }
  }

  fun rememberChat(session: NotificationSession, id: Long, user: ContactData?) = synchronized(storage) {
    if (session.matches(storage)) {
      if (null != user && null == localDataStore.getUser(user.userId)) {
        localDataStore.upsertUser(user)
      }
      storage.recentSearchChats = (listOf(id) + (storage.recentSearchChats - id)).take(20)
    }
  }

  fun clearRecentChats(session: NotificationSession) = synchronized(storage) {
    if (session.matches(storage)) {
      storage.recentSearchChats = emptyList()
    }
  }

  suspend fun searchUsers(query: String): List<ContactData> = contactApi.searchUsers(query)

  fun searchMessages(
    query: String,
    conversationId: String? = null,
    limit: Int = 30,
    offset: Int = 0
  ): List<MessageSearchResultData> =
    localDataStore.searchMessages(query, conversationId, limit, offset)

  fun rebuildSearchIndex(): Long = localDataStore.messageCount()
}
