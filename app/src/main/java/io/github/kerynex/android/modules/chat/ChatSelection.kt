package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.managers.MAX_DELETE_MESSAGES

internal val ChatMessageItem.selectableId: Long?
  get() {
    if (this !is ChatMessageItem.Remote || content is MessageContent.GroupEvent) {
      return null
    }
    return data.messageId.takeIf { 0L < it }
  }

internal fun ChatUiState.activeTarget(messageId: Long): ChatMessageItem.Remote? =
  messages.firstOrNull { it.selectableId == messageId && !it.recalled } as? ChatMessageItem.Remote

internal data class ChatSelection(val ids: Set<Long> = emptySet(), val deleting: Boolean = false) {
  val active get() = ids.isNotEmpty()

  fun toggle(id: Long): ChatSelection = when {
    deleting || 0L >= id            -> this
    id in ids                       -> copy(ids = ids - id)
    MAX_DELETE_MESSAGES <= ids.size -> this
    else                            -> copy(ids = ids + id)
  }

  // A second device can delete selected messages while a confirmation is open.
  fun retainAvailable(messages: List<ChatMessageItem>): ChatSelection {
    if (!active || deleting) {
      return this
    }
    val available = messages.mapNotNullTo(mutableSetOf()) { it.selectableId }
    return if (available.containsAll(ids)) this else copy(ids = ids.intersect(available))
  }
}
