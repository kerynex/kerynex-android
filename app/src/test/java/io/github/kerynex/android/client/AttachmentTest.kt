package io.github.kerynex.android.client

import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AttachmentTest {
    @Test fun streamsAcrossBufferBoundaries() {
        val bytes = ByteArray(82_123) { it.toByte() }
        val out = ByteArrayOutputStream()
        copyAttachment(bytes.inputStream(), out, bytes.size.toLong())
        assertArrayEquals(bytes, out.toByteArray())
    }

    @Test fun rejectsTruncatedAndOversizedDownloads() {
        val bytes = byteArrayOf(1, 2)
        for (size in listOf(1L, 3L)) {
            assertThrows(IOException::class.java) {
                copyAttachment(bytes.inputStream(), ByteArrayOutputStream(), size)
            }
        }
        for (size in listOf(0L, -1L, 104857601L)) {
            assertThrows(IllegalArgumentException::class.java) {
                copyAttachment(bytes.inputStream(), ByteArrayOutputStream(), size)
            }
        }
    }
}
