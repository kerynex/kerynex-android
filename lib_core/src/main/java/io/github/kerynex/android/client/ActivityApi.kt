package io.github.kerynex.android.client

import com.api.v1.*
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class ActivityHint(val owner: Int, val chat: Long, val root: Long = 0, val user: Int = 0,
                        val name: String = "", val revision: Long = 0, val expires: Long = 0)
data class Receipt(val delivered: Boolean, val readers: Int)
data class ReceiptBatch(val values: Map<Long, Receipt>, val names: List<String>, val next: Int)
data class Sharing(val typing: Boolean, val read: Boolean)

@Singleton
class ActivityApi @Inject constructor(
  private val factory: ApiClientFactory,
  private val headers: RpcHeaders,
  private val storage: SecureStorage
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val sequence = AtomicLong()
  private val incoming = MutableSharedFlow<ActivityHint>(extraBufferCapacity = 64)
  val hints = incoming.asSharedFlow()
  private val pending = mutableMapOf<Pair<String, Long>, MutableSet<Long>>()

  internal fun hint(event: ActivityHint) { incoming.tryEmit(event) }

  fun session() = NotificationSession.current(storage)

  internal fun delivered(session: NotificationSession, chat: Long, id: Long) {
    if (chat ushr 32 == 0L) return
    val key = session.id to chat
    synchronized(pending) {
      pending[key]?.let { it.add(id); return }
      pending[key] = mutableSetOf(id)
    }
    scope.launch {
      delay(200)
      val ids = synchronized(pending) { pending.remove(key)?.toList().orEmpty() }
      for (batch in ids.chunked(50)) {
        if (!session.matches(storage)) return@launch
        runCatching { confirm(session, chat, 0, batch) }
      }
    }
  }

  fun type(session: NotificationSession, chat: Long, root: Long, active: Boolean) {
    val seq = sequence.updateAndGet { maxOf(it + 1, System.currentTimeMillis() * 1000) }
    scope.launch {
      if (!session.matches(storage)) return@launch
      runCatching {
        val q = SetTypingRequest.newBuilder().setConversationId(chat).setThreadRootId(root)
          .setActive(active).setSequence(seq).build()
        withTimeout(2600) {
          factory.createClients().activity.send("/api.v1.ActivityService/SetTyping", q,
            headers.forSession(session), SetTypingResponse.parser()).requireMessage()
        }
      }
    }
  }

  suspend fun confirm(session: NotificationSession, chat: Long, through: Long, ids: List<Long> = emptyList()) {
    val q = ConfirmActivityRequest.newBuilder().setConversationId(chat).setReadThrough(through)
      .addAllDeliveredIds(ids).build()
    factory.createClients().activity.send("/api.v1.ActivityService/ConfirmActivity", q,
      headers.forSession(session), ConfirmActivityResponse.parser()).requireMessage()
  }

  suspend fun receipts(session: NotificationSession, chat: Long, ids: List<Long>, detail: Long = 0, after: Int = 0): ReceiptBatch {
    val q = GetReceiptsRequest.newBuilder().setConversationId(chat).addAllMessageIds(ids)
      .setListForId(detail).setAfterUserId(after).build()
    val page = factory.createClients().activity.send("/api.v1.ActivityService/GetReceipts", q,
      headers.forSession(session), GetReceiptsResponse.parser()).requireMessage()
    check(session.matches(storage))
    return ReceiptBatch(page.receiptsList.associate { it.messageId to Receipt(it.delivered, it.readCount) },
      page.readersList.map { it.name }, page.nextUserId)
  }

  suspend fun settings(session: NotificationSession, typing: Boolean? = null, read: Boolean? = null): Sharing {
    val q = ActivitySettingsRequest.newBuilder()
    typing?.let { q.setShareTyping(it) }
    read?.let { q.setShareRead(it) }
    val state = factory.createClients().activity.send("/api.v1.ActivityService/ActivitySettings", q.build(),
      headers.forSession(session), ActivitySettingsResponse.parser()).requireMessage()
    check(session.matches(storage))
    return Sharing(state.shareTyping, state.shareRead)
  }
}
