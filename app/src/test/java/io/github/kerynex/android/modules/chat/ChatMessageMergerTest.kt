package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.LocalMessageData
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessageReplyContextData
import io.github.kerynex.android.core.MessageSendState
import io.github.kerynex.android.core.MessageTimelineData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageMergerTest {
  @Test
  fun uploadKeepsOneKeyAndADiscardOnlyRemovesItsOwnPreview() {
    val queue = ChatOutbox()
    val first = local(101L, 300L, state = MessageSendState.SENDING)
      .copy(content = MessageContent.Image("", 0, 0))
    val key = queue.stage(first).single().stableId
    val second = first.copy(clientMessageId = 102L)
    queue.stage(second)
    val complete = first.copy(content = MessageContent.Image("stored", 400, 300))
    assertEquals(2, queue.stage(complete).size)
    val kept = queue.discard(second.clientMessageId).single()
    assertEquals(key, kept.stableId)
    assertEquals(complete.content, kept.content)
    assertEquals(key, queue.accept(MessageTimelineData(emptyList(), listOf(complete))).single().stableId)
  }

  @Test
  fun pendingBubbleSurvivesStaleSnapshotsAndKeepsItsKeyThroughBothAcks() {
    val queue = ChatOutbox()
    val local = local(201L, 300L, state = MessageSendState.SENDING)
    val staged = queue.stage(local)
      .single()
    assertEquals(MessageSendState.SENDING, staged.sendState)
    assertEquals(listOf(staged), queue.accept(MessageTimelineData(emptyList(), emptyList())))
    val sent = local.copy(serverMessageId = 50L, sendState = MessageSendState.SENT)
    val confirmed = queue.accept(MessageTimelineData(emptyList(), listOf(sent)))
      .single()
    assertEquals(staged.stableId, confirmed.stableId)
    assertEquals(MessageSendState.SENT, confirmed.sendState)
    val echo = remote(50L, 400L)
      .copy(senderId = 1, clientMessageId = 201L)
    val delivered = queue.accept(MessageTimelineData(listOf(echo, echo), listOf(sent)))
      .single()
    assertEquals(staged.stableId, delivered.stableId)
    assertTrue(delivered is ChatMessageItem.Remote)
  }

  @Test
  fun pushCanOvertakePersistenceAndHttpForTwoIdenticalMessages() {
    val queue = ChatOutbox()
    val first = local(101L, 300L, state = MessageSendState.SENDING)
    val second = first.copy(clientMessageId = 102L)
    queue.stage(first)
    val keys = queue.stage(second)
      .map { it.stableId }
    assertEquals(2, keys.toSet().size)
    val echo = remote(12L, 301L)
      .copy(senderId = 1, clientMessageId = 102L, content = first.content)
    val result = queue.accept(MessageTimelineData(listOf(echo), emptyList()))
    assertEquals(keys, result.map { it.stableId })
    assertTrue(result.first() is ChatMessageItem.Remote)
    assertEquals(null, queue.failed(102L))
    assertEquals(2, ChatMessageMerger.merge(listOf(echo.copy(senderId = 2)), listOf(second)).size)
    assertEquals(2, ChatMessageMerger.merge(listOf(echo.copy(conversationId = "99")), listOf(second)).size)
    assertEquals(2, ChatMessageMerger.merge(listOf(echo.copy(clientMessageId = 0)), listOf(second)).size)
  }

  @Test
  fun `keeps failed and sending local messages in time order`() {
    val merged = ChatMessageMerger.merge(
      remoteMessages = listOf(remote(id = 10L, createdAt = 100L)),
      localMessages = listOf(
        local(id = 101L, createdAt = 300L, state = MessageSendState.SENDING),
        local(id = 102L, createdAt = 200L, state = MessageSendState.FAILED, replyToMessageId = 10L)
      )
    )

    assertEquals(
      listOf("client:100:1:101", "client:100:1:102", "remote:100:10"),
      merged.map { it.stableId }
    )
    assertEquals(MessageSendState.SENDING, merged[0].sendState)
    assertEquals(MessageSendState.FAILED, merged[1].sendState)
    assertEquals(10L, merged[1].replyToMessageId)
    assertEquals(ChatReplyPreview(10L, 2, "", "remote-10"), merged[1].replyPreview)
  }

  @Test
  fun `hides local sent echo after matching remote message arrives`() {
    val merged = ChatMessageMerger.merge(
      remoteMessages = listOf(remote(id = 50L, createdAt = 400L)),
      localMessages = listOf(
        local(
          id = 201L,
          createdAt = 300L,
          serverMessageId = 50L,
          state = MessageSendState.SENT
        )
      )
    )

    assertEquals(listOf("remote:100:50"), merged.map { it.stableId })
    assertTrue(merged.single() is ChatMessageItem.Remote)
  }

  @Test
  fun `exposes remote reply target for the chat UI`() {
    val merged = ChatMessageMerger.merge(
      remoteMessages = listOf(
        remote(id = 51L, createdAt = 500L, replyToMessageId = 50L),
        remote(id = 50L, createdAt = 400L)
      ),
      localMessages = emptyList()
    )

    assertEquals(50L, merged.first().replyToMessageId)
    assertEquals(ChatReplyPreview(50L, 2, "", "remote-50"), merged.first().replyPreview)
  }

  @Test
  fun `uses only current visible content for reply previews`() {
    val merged = ChatMessageMerger.merge(
      remoteMessages = listOf(
        remote(
          id = 51L,
          createdAt = 500L,
          replyToMessageId = 50L,
          replyContext = MessageReplyContextData(50L, 9, "Alice", "persisted")
        ),
        remote(id = 50L, createdAt = 400L)
      ),
      localMessages = emptyList()
    )

    assertEquals(ChatReplyPreview(50L, 2, "", "remote-50"), merged.first().replyPreview)
    val reply = (merged.first() as ChatMessageItem.Remote).data
    val other = remote(id = 50L, createdAt = 400L).copy(conversationId = "999")
    assertEquals(null, ChatMessageMerger.merge(listOf(reply, other), emptyList()).first().replyPreview)
    assertEquals(null, ChatMessageMerger.merge(listOf(reply), emptyList()).single().replyPreview)
  }

  @Test
  fun `finds only remote messages by server id`() {
    val merged = ChatMessageMerger.merge(
      remoteMessages = listOf(remote(id = 10L, createdAt = 200L)),
      localMessages = listOf(local(id = 10L, createdAt = 300L, state = MessageSendState.SENDING))
    )

    assertEquals(1, ChatMessageIndex.remoteIndexOf(merged, 10L))
    assertEquals(-1, ChatMessageIndex.remoteIndexOf(merged, 999L))
  }

  private fun remote(
    id: Long,
    createdAt: Long,
    replyToMessageId: Long? = null,
    replyContext: MessageReplyContextData? = null
  ): MessageData =
    MessageData(
      conversationId = "100",
      messageId = id,
      senderId = 2,
      content = MessageContent.Text("remote-$id"),
      replyToMessageId = replyToMessageId,
      replyContext = replyContext,
      createdAt = createdAt,
      edited = false,
      recalled = false
    )

  private fun local(
    id: Long,
    createdAt: Long,
    serverMessageId: Long? = null,
    replyToMessageId: Long? = null,
    state: MessageSendState
  ): LocalMessageData =
    LocalMessageData(
      clientMessageId = id,
      conversationId = "100",
      serverMessageId = serverMessageId,
      senderId = 1,
      content = MessageContent.Text("local-$id"),
      replyToMessageId = replyToMessageId,
      createdAt = createdAt,
      sendState = state
    )
}
