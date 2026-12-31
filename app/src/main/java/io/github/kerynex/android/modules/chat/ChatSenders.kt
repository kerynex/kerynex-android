package io.github.kerynex.android.modules.chat

import android.content.Context
import io.github.kerynex.android.R
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.managers.UserManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ChatSenders(
  private val scope: CoroutineScope,
  private val context: Context,
  private val storage: SecureStorage,
  private val users: UserManager,
  private val state: MutableStateFlow<ChatUiState>
) {
  private val login = if (state.value.isGroupConversation) {
    scope.async(Dispatchers.IO) {
      try {
        NotificationSession.current(storage)
      } catch (x: Throwable) {
        ensureActive()
        null
      }
    }
  } else {
    null
  }
  private val resolving = mutableSetOf<Int>()
  private val profiles = mutableMapOf<Int, ContactData>()

  private suspend fun cachedUser(id: Int): ContactData? {
    currentCoroutineContext()
      .ensureActive()
    return try {
      users.getCachedPublicProfile(id)
    } catch (x: Throwable) {
      currentCoroutineContext()
        .ensureActive()
      null
    }
  }

  // Read only the cache before publishing group rows. Missing users never hold up a message on the network.
  suspend fun prepare(messages: List<MessageData>, owner: Int): List<ContactData> {
    val current = state.value
    val missing = mutableSetOf<Int>()
    fun include(id: Int) {
      if (0 < id && id !in resolving && id !in current.senderNames && (null == login || id != owner)) {
        missing.add(id)
      }
    }
    for (message in messages) {
      include(message.senderId)
      message.replyContext?.let { include(it.senderId) }
      (message.content as? MessageContent.GroupEvent)
        ?.let { event ->
          event.memberIds.forEach(::include)
          event.inviterId?.let(::include)
          event.operatorId?.let(::include)
        }
    }
    if (missing.isEmpty()) {
      return emptyList()
    }
    val session = login?.await()
    val cached: List<ContactData> = if (null == login) {
      emptyList()
    } else {
      if (null == session || owner != session.owner) {
        return emptyList()
      }
      withContext(Dispatchers.IO) {
        val found = missing.mapNotNull { cachedUser(it) }
        if (session.matches(storage)) found else null
      } ?: return emptyList()
    }
    cached.forEach { missing.remove(it.userId) }
    missing.removeAll { it in state.value.senderNames }
    if (missing.isNotEmpty()) {
      resolve(missing, session)
    }
    return cached
  }

  private fun resolve(ids: Set<Int>, session: NotificationSession?) {
    resolving.addAll(ids)
    scope.launch {
      try {
        // BatchGetUserInfo accepts at most 200 IDs, including participants in group events.
        for (batch in ids.chunked(200)) {
          val pending = batch.filterNot(state.value.senderNames::containsKey)
          if (pending.isEmpty()) {
            continue
          }
          val found: List<ContactData> = withContext(Dispatchers.IO) {
            if (null != session && !session.matches(storage)) {
              return@withContext emptyList()
            }
            val result = users.batchGetUserInfo(pending)
            if (null == session || session.matches(storage)) result else emptyList()
          }
          state.update { withCached(it, found) }
        }
      } catch (x: Throwable) {
        // The next history refresh can retry without clearing names already on screen.
        ensureActive()
      } finally {
        resolving.removeAll(ids)
      }
    }
  }

  fun withCached(current: ChatUiState, cached: List<ContactData>): ChatUiState {
    if (cached.isEmpty()) {
      return current
    }
    return merge(current, cached.filterNot { it.userId in current.senderNames })
  }

  suspend fun accept(related: List<ContactData>) {
    if (related.isEmpty()) {
      return
    }
    val session = login?.await() ?: return
    val senders = withContext(Dispatchers.IO) {
      // History has fresh public names and avatars, but only the local contact owns an alias.
      val result = related.map { user ->
        if (session.owner == user.userId || null != user.alias) {
          user
        } else {
          val alias = cachedUser(user.userId)?.alias
          if (null == alias) user else user.copy(alias = alias)
        }
      }
      if (session.matches(storage)) result else null
    } ?: return
    withContext(Dispatchers.Main.immediate) {
      // A profile refreshed by the user is more authoritative than a history page still in flight.
      val incoming = senders.filter { 0 < it.userId && it.userId !in profiles }
      state.update { merge(it, incoming) }
    }
  }

  fun update(user: ContactData) {
    val active = login ?: return
    if (0 >= user.userId || user == profiles[user.userId]) {
      return
    }
    profiles[user.userId] = user
    scope.launch {
      val session = active.await() ?: return@launch
      val valid = withContext(Dispatchers.IO) { session.matches(storage) }
      if (valid && profiles[user.userId] === user) {
        state.update { merge(it, listOf(user)) }
      }
    }
  }

  private fun merge(current: ChatUiState, incoming: List<ContactData>): ChatUiState {
    if (incoming.isEmpty()) {
      return current
    }
    val names = current.senderNames.toMutableMap()
    val avatars = current.senderAvatarURLs.toMutableMap()
    for (user in incoming) {
      names[user.userId] = user.alias?.takeIf { it.isNotBlank() }
        ?: user.nickname.takeIf { it.isNotBlank() }
        ?: user.username.takeIf { it.isNotBlank() }
        ?: context.getString(R.string.chat_user_fallback, user.userId)
      avatars[user.userId] = user.avatarURL
    }
    return current.copy(senderNames = names, senderAvatarURLs = avatars)
  }
}
