package io.github.kerynex.android.ui.screens.chat

import io.github.kerynex.android.R
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DocumentExportTest {
    @Test fun quotaAndDiskErrorsPreserveCleanupOutcome() = runBlocking {
        for (detail in listOf("ENOSPC", "EDQUOT", "No space left on device", "Disk quota exceeded")) {
            for (removed in listOf(true, false)) {
                var calls = 0
                val failure = runCatching {
                    exportNewDocument({ calls++; removed }) { throw IOException("write", IOException(detail)) }
                }.exceptionOrNull() as AttachmentSaveFailure
                assertEquals(1, calls)
                assertEquals(if (removed) R.string.attachment_space_full else R.string.attachment_space_partial, failure.messageId)
                assertFalse(failure.message.orEmpty().contains(detail))
            }
        }
    }

    @Test fun otherFailuresAndRefusedCleanup() = runBlocking {
        for (removed in listOf(true, false)) {
            val failure = runCatching {
                exportNewDocument({ if (!removed) throw SecurityException() else true }) { throw IOException("read") }
            }.exceptionOrNull() as AttachmentSaveFailure
            assertEquals(if (removed) R.string.attachment_save_failed else R.string.attachment_save_partial, failure.messageId)
        }
    }

    @Test fun completedFileIsRetainedAndCancellationPropagates() = runBlocking {
        var removed = false
        exportNewDocument({ removed = true; true }) {}
        assertFalse(removed)
        val cancellation = CancellationException("cancelled")
        val result = runCatching { exportNewDocument({ removed = true; true }) { throw cancellation } }
        assertTrue(removed)
        assertSame(cancellation, result.exceptionOrNull())
    }
}
