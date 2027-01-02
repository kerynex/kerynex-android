package io.github.kerynex.android.modules.chat

import android.os.SystemClock
import io.github.kerynex.android.client.*
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.isRetryableBackgroundRpcError
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal fun refreshReceipts(
  previous: Map<Long, Receipt>,
  ids: List<Long>,
  result: Result<ReceiptBatch>,
  sameLogin: Boolean
): Map<Long, Receipt> {
  if (!sameLogin) return emptyMap()
  return result.fold(
    onSuccess = { it.values },
    onFailure = {
      // A transport failure is not a new receipt. Never reuse data on access denial.
      if (it.isRetryableBackgroundRpcError()) previous.filterKeys(ids.toSet()::contains) else emptyMap()
    }
  )
}

internal class ChatActivitySignals(
  private val api: ActivityApi, private val chat: Long, private val root: Long,
  private val scope: CoroutineScope
) {
  private val refresh = Channel<Unit>(Channel.CONFLATED)
  private val labels = MutableStateFlow<List<String>>(emptyList())
  private val summaries = MutableStateFlow<Map<Long,Receipt>>(emptyMap())
  val typing = labels.asStateFlow()
  val receipts = summaries.asStateFlow()
  private var active: Job? = null
  private var session: NotificationSession? = null
  private var lastInput = 0L
  private var visibleIds = emptyList<Long>()
  private var latest = 0L

  fun visible() {
    if (active != null) return
    val owner = api.session() ?: return
    session = owner
    active = scope.launch {
      val peers = mutableMapOf<Int, ActivityHint>()
      launch {
        api.hints.collect { e ->
          if (e.owner != owner.owner || e.chat != chat) return@collect
          if (e.user == 0) refresh.trySend(Unit)
          else if (e.root == root && e.revision > (peers[e.user]?.revision ?: 0L)) peers[e.user] = e
        }
      }
      launch {
        while (isActive) {
          val now = System.currentTimeMillis()
          peers.values.removeAll { it.revision / 1000 < now - 30000 }
          labels.value = peers.values.filter { it.expires > now }.map { it.name }
          delay(400)
        }
      }
      var confirmed = 0L
      while (isActive) {
        delay(200)
        val through = latest
        if (through > confirmed && root == 0L) {
          runCatching { api.confirm(owner, chat, through) }.onSuccess { confirmed = through }
        }
        val ids = visibleIds
        if (ids.isNotEmpty()) {
          val results = runCatching { api.receipts(owner, chat, ids) }
          if (isActive && ids == visibleIds) {
            val sameLogin = results.isSuccess || api.session()?.id == owner.id
            summaries.value = refreshReceipts(summaries.value, ids, results, sameLogin)
          }
        }
        withTimeoutOrNull(if (chat ushr 32 == 0L) 6000L else 20000L) { refresh.receive() }
      }
    }
  }

  fun hidden() {
    edit(false)
    session = null
    summaries.value = emptyMap()
    active?.cancel()
    active = null
    labels.value = emptyList()
  }

  fun entry(id: Long) {
    if (id > latest) { latest = id; refresh.trySend(Unit) }
  }

  fun rows(ids: List<Long>) {
    val next = ids.distinct().take(50)
    if (visibleIds == next) return
    visibleIds = next
    refresh.trySend(Unit)
  }

  fun edit(on: Boolean) {
    val owner = session ?: return
    val now = SystemClock.elapsedRealtime()
    if (on && lastInput != 0L && now - lastInput < 3000L || !on && lastInput == 0L) return
    lastInput = if (on) now else 0
    api.type(owner, chat, root, on)
  }

  suspend fun readers(id: Long, after: Int) = api.receipts(checkNotNull(session), chat, listOf(id), id, after)
}
