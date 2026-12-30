package io.github.kerynex.android.client

import androidx.test.platform.app.InstrumentationRegistry
import io.github.kerynex.android.core.LocalMessageData
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageSendState
import io.github.kerynex.android.local.LocalDataStore
import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentQueueTest {
    @Test
    fun queuedAttachmentsRetainUploadMetadata() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LocalDataStore(context)
        val payloads = listOf(
            MessageContent.Image("photo", 11, 12, 13L, "image/png", "thumb"),
            MessageContent.Audio("voice", 250, 128L, "transcript"),
            MessageContent.Video("clip", 750, 20, 10, "preview", 4096L),
            MessageContent.File("doc", "notes.txt", 12L, "text/plain")
        )
        for (content in payloads) {
            val id = System.nanoTime()
            val queued = LocalMessageData(
                id, "10", null, 7, content, null, System.currentTimeMillis(), MessageSendState.SENDING
            )
            try {
                store.upsertLocalMessage(queued)
                assertEquals(queued, store.getLocalMessage(id))
                assertEquals(queued, store.listLocalMessages(10).single { it.clientMessageId == id })
            } finally {
                store.deleteLocalMessage(id)
            }
        }
    }
}
