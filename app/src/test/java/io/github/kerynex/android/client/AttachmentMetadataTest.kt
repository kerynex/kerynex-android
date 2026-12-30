package io.github.kerynex.android.client

import com.shared.v1.MessageBody
import io.github.kerynex.android.core.MessageContent
import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentMetadataTest {
    @Test
    fun preservesImageAndFileMetadataOnTheWire() {
        val image = imageBody("photo", 640, 480, 8192L, "image/png", "thumb")
        val file = fileBody("file", "report.pdf", 4096L, "application/pdf")
        assertEquals(
            MessageContent.Image("photo", 640, 480, 8192L, "image/png", "thumb"),
            MessageBody.parseFrom(image.toByteArray()).toMessageContent()
        )
        assertEquals(
            MessageContent.File("file", "report.pdf", 4096L, "application/pdf"),
            MessageBody.parseFrom(file.toByteArray()).toMessageContent()
        )
    }
}
