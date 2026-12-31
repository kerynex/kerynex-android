package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.GroupEventType
import io.github.kerynex.android.core.LocalMessageData
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessageSendState
import io.github.kerynex.android.core.managers.MAX_DELETE_MESSAGES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ChatSelectionTest {
  private fun remote(id: Long, content: MessageContent = MessageContent.Text("test")) =
    ChatMessageItem.Remote(MessageData("1", id, 7, content, null, null, 1, false, false))

  @Test
  fun onlyPersistedUserMessagesHaveASelectionId() {
    val queued = LocalMessageData(11L, "1", null, 7, MessageContent.Audio("file", 50), 3L, 1, MessageSendState.SENDING)
    val local = ChatMessageItem.Local(queued)
    assertNull(local.selectableId)
    assertNull(remote(0L).selectableId)
    assertNull(remote(3L, MessageContent.GroupEvent(1, GroupEventType.MEMBER_LEFT)).selectableId)
    val image = remote(9L, MessageContent.Image("img", 48, 48))
    assertEquals(9L, image.selectableId)
  }

  @Test
  fun selectionSurvivesReorderingAndDropsMessagesDeletedByAnotherDevice() {
    val selected = ChatSelection()
      .toggle(1L)
      .toggle(4L)
    val changed = listOf(remote(5L), remote(4L), remote(1L))
    assertSame(selected, selected.retainAvailable(changed))
    val remaining = selected.retainAvailable(listOf(remote(5L), remote(1L)))
    assertEquals(setOf(1L), remaining.ids)
    val cleared = remaining.toggle(1L)
    assertFalse(cleared.active)
    assertEquals(setOf(1L, 4L), selected.ids)
  }

  @Test
  fun batchLimitAllowsDeselectingAndAnActiveRequestFreezesTheConfirmedIds() {
    val fullIds = (1L..MAX_DELETE_MESSAGES.toLong())
      .toSet()
    val full = ChatSelection(fullIds)
    val nextId = MAX_DELETE_MESSAGES + 1L
    assertSame(full, full.toggle(nextId))
    val replacement = full.toggle(1L)
      .toggle(nextId)
    assertEquals(full.ids - 1L + nextId, replacement.ids)
    val busy = replacement.copy(deleting = true)
    assertSame(busy, busy.toggle(nextId))
    assertSame(busy, busy.retainAvailable(emptyList()))
  }
}
