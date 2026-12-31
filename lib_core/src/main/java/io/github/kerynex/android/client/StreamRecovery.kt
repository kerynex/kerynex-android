package io.github.kerynex.android.client

import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.local.LocalDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Only the durable START/END events participate in GetDifference. Recover lost deltas separately.
internal suspend fun recoverStreams(
  api: MessageApi,
  store: LocalDataStore,
  storage: SecureStorage,
  session: NotificationSession,
  conversation: Long? = null
): Int {
  if (!session.matches(storage)) {
    return 0
  }
  var recovered = 0
  for ((chat, id) in store.unfinishedStreams(conversation)) {
    currentCoroutineContext()
      .ensureActive()
    if (!session.matches(storage)) {
      break
    }
    try {
      val item = api.getMessage(chat, id, session)
      currentCoroutineContext()
        .ensureActive()
      if (item.messageId != id || item.conversationId != chat.toString()) {
        continue
      }
      synchronized(storage) {
        if (session.matches(storage) && store.recoverStream(item)) {
          ++recovered
        }
      }
    } catch (x: Throwable) {
      if (x is CancellationException) {
        throw x
      }
      // A deleted message or lost membership must not prevent recovery of other streams.
      currentCoroutineContext()
        .ensureActive()
    }
  }
  return recovered
}
