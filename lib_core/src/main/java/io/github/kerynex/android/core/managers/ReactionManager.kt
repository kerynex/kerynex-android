package io.github.kerynex.android.core.managers

import com.api.v1.*
import io.github.kerynex.android.client.*
import io.github.kerynex.android.core.ReactionConfig
import io.github.kerynex.android.core.Reactor
import io.github.kerynex.android.core.ReactorBatch
import io.github.kerynex.android.local.LocalDataStore
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReactionManager @Inject constructor(
  private val factory: ApiClientFactory,
  private val headers: RpcHeaders,
  private val auth: AuthApi,
  private val cache: LocalDataStore,
  private val secure: io.github.kerynex.android.core.SecureStorage
) {
  suspend fun configuration(): ReactionConfig = auth.getClientConfig().reactions

  suspend fun set(conversationId: Long, messageId: Long, emoji: String, present: Boolean) {
    val owner = secure.getUserId()
    val session = secure.notificationSession()
    val clients = factory.createClients()
    val view = if (present) {
      val request = SetMessageReactionRequest.newBuilder()
        .setConversationId(conversationId)
        .setMessageId(messageId)
        .setEmoji(emoji)
        .build()
      clients.messages.setMessageReaction(request, headers.current())
        .requireMessage()
        .reactions
    } else {
      val request = RemoveMessageReactionRequest.newBuilder()
        .setConversationId(conversationId)
        .setMessageId(messageId)
        .setEmoji(emoji)
        .build()
      clients.messages.removeMessageReaction(request, headers.current())
        .requireMessage()
        .reactions
    }
    if (owner == secure.getUserId() && session == secure.notificationSession() && secure.hasTokens()) {
      cache.upsertReactions(view)
    }
  }

  suspend fun reactors(conversationId: Long, messageId: Long, emoji: String, after: Int = 0): ReactorBatch {
    val request = ListMessageReactorsRequest.newBuilder()
      .setConversationId(conversationId)
      .setMessageId(messageId)
      .setEmoji(emoji)
      .setAfterUserId(after)
      .setLimit(30)
      .build()
    val result = factory.createClients()
      .messages
      .listMessageReactors(request, headers.current())
      .requireMessage()
    return ReactorBatch(
      result.usersList.map { Reactor(it.userId, it.username, it.nickname) },
      result.nextUserId,
      result.hasMore
    )
  }
}
