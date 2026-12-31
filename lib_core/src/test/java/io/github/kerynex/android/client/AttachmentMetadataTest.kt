package io.github.kerynex.android.client

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import io.github.kerynex.android.core.MessageSendState
import io.github.kerynex.android.core.LocalMessageData
import com.shared.v1.MessageBody
import io.github.kerynex.android.core.MessageContent
import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentMetadataTest {
  @Test
  fun attachmentRetriesKeepBothTheClientIdAndReplyTarget() {
    val attachments = listOf(
      MessageContent.Image("photo", 120, 80, 512L, "image/png", "thumbnail"),
      MessageContent.Audio("voice", 2600, 600L),
      MessageContent.Video("clip", 7200, 480, 360, "poster", 4096L),
      MessageContent.File("document", "sample.pdf", 1024L, "application/pdf")
    )
    for (content in attachments) {
      val message = LocalMessageData(123L, "456", null, 7, content, 789L, 10L, MessageSendState.SENDING)
      val original = message.toSendRequest()
      val retry = message.copy(sendState = MessageSendState.FAILED)
        .toSendRequest()
      assertEquals(original, retry)
      assertEquals(123L, retry.clientMessageId)
      assertEquals(456L, retry.conversationId)
      assertTrue(retry.hasReplyToMessageId())
      assertEquals(789L, retry.replyToMessageId)
      assertEquals(content, retry.body.toMessageContent())
      val standalone = message.copy(replyToMessageId = null)
        .toSendRequest()
      assertFalse(standalone.hasReplyToMessageId())
    }
  }

  @Test
  fun preservesImageAndFileMetadataOnTheWire() {
    val image = MessageContent.Image("photo", 640, 480, 8192L, "image/png", "thumb")
    val file = MessageContent.File("file", "report.pdf", 4096L, "application/pdf")
    assertEquals(image, MessageBody.parseFrom(imageBody(image).toByteArray()).toMessageContent())
    assertEquals(file, MessageBody.parseFrom(fileBody(file).toByteArray()).toMessageContent())
  }
}
