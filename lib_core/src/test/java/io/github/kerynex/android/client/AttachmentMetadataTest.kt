package io.github.kerynex.android.client

import com.shared.v1.MessageBody
import io.github.kerynex.android.core.MessageContent
import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentMetadataTest {
  @Test
  fun preservesImageAndFileMetadataOnTheWire() {
    val image = MessageContent.Image("photo", 640, 480, 8192L, "image/png", "thumb")
    val file = MessageContent.File("file", "report.pdf", 4096L, "application/pdf")
    assertEquals(image, MessageBody.parseFrom(imageBody(image).toByteArray()).toMessageContent())
    assertEquals(file, MessageBody.parseFrom(fileBody(file).toByteArray()).toMessageContent())
  }
}
