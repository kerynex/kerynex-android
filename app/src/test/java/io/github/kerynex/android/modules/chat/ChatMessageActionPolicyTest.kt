package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessageStreamPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageActionPolicyTest {
  @Test
  fun `text messages can be copied replied edited and recalled by sender`() {
    val state = ChatMessageActionPolicy.forMessage(
      message = remote(content = MessageContent.Text("hello"), senderId = 7),
      currentUserId = 7,
      pendingActionMessageId = null
    )

    assertTrue(state.canReply)
    assertTrue(state.canCopy)
    assertTrue(state.canEdit)
    assertTrue(state.canRecall)
    assertTrue(state.canDelete)
    assertEquals("hello", state.copyText)
  }

  @Test
  fun `markdown can be copied but not edited`() {
    val state = ChatMessageActionPolicy.forMessage(
      message = remote(content = MessageContent.Markdown("# hello"), senderId = 7),
      currentUserId = 7,
      pendingActionMessageId = null
    )

    assertTrue(state.canCopy)
    assertFalse(state.canEdit)
    assertEquals("# hello", state.copyText)
  }

  @Test
  fun `stream partial content can be copied but not edited`() {
    val state = ChatMessageActionPolicy.forMessage(
      message = remote(
        content = MessageContent.Stream(
          phase = MessageStreamPhase.DELTA,
          accumulatedText = "partial response"
        ),
        senderId = 8
      ),
      currentUserId = 7,
      pendingActionMessageId = null
    )

    assertTrue(state.canCopy)
    assertFalse(state.canEdit)
    assertEquals("partial response", state.copyText)
  }

  @Test
  fun `recalled messages can only be deleted`() {
    val state = ChatMessageActionPolicy.forMessage(
      message = remote(content = MessageContent.Recalled, senderId = 7, recalled = true),
      currentUserId = 7,
      pendingActionMessageId = null
    )

    assertFalse(state.canReply)
    assertFalse(state.canCopy)
    assertFalse(state.canEdit)
    assertFalse(state.canRecall)
    assertTrue(state.canDelete)
    assertNull(state.copyText)
  }

  @Test
  fun `pending action disables menu commands`() {
    val state = ChatMessageActionPolicy.forMessage(
      message = remote(content = MessageContent.Text("hello"), messageId = 10L, senderId = 7),
      currentUserId = 7,
      pendingActionMessageId = 10L
    )

    assertTrue(state.isPending)
    assertFalse(state.canReply)
    assertFalse(state.canCopy)
    assertFalse(state.canEdit)
    assertFalse(state.canRecall)
    assertFalse(state.canDelete)
  }

  @Test
  fun `active targets use current content and expire on recall or removal`() {
    val message = remote(MessageContent.Text("original"), senderId = 7)
    val edited = message.copy(data = message.data.copy(content = MessageContent.Text("updated"), edited = true))
    val state = ChatUiState(messages = listOf(edited))
    assertEquals(edited, state.activeTarget(message.data.messageId))
    val recalled = edited.copy(data = edited.data.copy(content = MessageContent.Recalled, recalled = true))
    assertFalse(recalled.edited)
    assertNull(state.copy(messages = listOf(recalled)).activeTarget(message.data.messageId))
    assertNull(state.copy(messages = emptyList()).activeTarget(message.data.messageId))
  }

  private fun remote(
    content: MessageContent,
    messageId: Long = 10L,
    senderId: Int,
    recalled: Boolean = false
  ): ChatMessageItem.Remote {
    return ChatMessageItem.Remote(
      MessageData(
        conversationId = "100",
        messageId = messageId,
        senderId = senderId,
        content = content,
        replyToMessageId = null,
        replyContext = null,
        createdAt = 1000L,
        edited = false,
        recalled = recalled
      )
    )
  }
}
