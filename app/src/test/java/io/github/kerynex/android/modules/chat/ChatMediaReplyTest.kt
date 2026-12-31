package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.LocalMessageData
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessageSendState
import io.github.kerynex.android.core.MessageTimelineData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatMediaReplyTest {
  @Test
  fun previewUploadRetryAndServerEchoKeepTheReplyOnOneBubble() {
    val original = MessageData("1", 2L, 7, MessageContent.Text("original"), null, null, 1L, false, false)
    val preview = LocalMessageData(3L, "1", null, 8, MessageContent.Video("", 1200), 2L, 2L, MessageSendState.SENDING)
    val outbox = ChatOutbox()
    outbox.accept(MessageTimelineData(listOf(original), emptyList()))
    val first = outbox.stage(preview)
      .first()
    assertEquals(2L, first.replyToMessageId)
    assertEquals("original", first.replyPreview?.text)
    val uploaded = preview.copy(content = MessageContent.Video("clip", 1200, 320, 240, "thumbnail", 4096L))
    outbox.stage(uploaded)
    outbox.failed(3L)
    assertEquals(uploaded, outbox.retry(3L))
    val echo = MessageData("1", 4L, 8, uploaded.content, 2L, null, 3L, false, false, clientMessageId = 3L)
    val confirmed = outbox.accept(MessageTimelineData(listOf(echo, original), listOf(uploaded)))
    assertEquals(2, confirmed.size)
    val reply = confirmed.first()
    assertEquals(first.stableId, reply.stableId)
    assertEquals(first.replyPreview, reply.replyPreview)
    assertNull(outbox.retry(3L))
  }
}
