package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.LocalMessageData
import io.github.kerynex.android.core.MessageSendState
import io.github.kerynex.android.core.MessageTimelineData

internal class ChatOutbox {
  private var snapshot = MessageTimelineData(emptyList(), emptyList())
  private val pending = linkedMapOf<Long, LocalMessageData>()

  fun stage(message: LocalMessageData): List<ChatMessageItem> {
    pending[message.clientMessageId] = message
    return items()
  }

  fun accept(timeline: MessageTimelineData): List<ChatMessageItem> {
    snapshot = timeline
    // The DB can emit an older snapshot or skip directly to a confirmed echo.
    if (pending.isNotEmpty()) {
      timeline.local.forEach { confirm(it.conversationId, it.senderId, it.clientMessageId) }
      timeline.remote.forEach { confirm(it.conversationId, it.senderId, it.clientMessageId) }
    }
    return items()
  }

  private fun confirm(conversation: String, sender: Int, id: Long) {
    val message = pending[id] ?: return
    if (message.conversationId == conversation && message.senderId == sender) {
      pending.remove(id)
    }
  }

  fun failed(id: Long): List<ChatMessageItem>? {
    val message = pending[id] ?: return null
    return stage(message.copy(sendState = MessageSendState.FAILED))
  }

  fun retry(id: Long): LocalMessageData? = pending[id]?.copy(sendState = MessageSendState.SENDING)

  fun discard(id: Long): List<ChatMessageItem> {
    pending.remove(id)
    return items()
  }

  private fun items() = ChatMessageMerger.merge(snapshot.remote, snapshot.local + pending.values)
}
