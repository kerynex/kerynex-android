package io.github.kerynex.android.client

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadRetryTest {
    @Test fun truncatedReadsRestartWithFreshOutput() = runBlocking {
        var calls = 0
        val bytes = "complete".toByteArray()
        val result = ByteArrayOutputStream()
        retryDownload(System.currentTimeMillis() + 60_000) {
            result.reset()
            val input = if (++calls == 1) "bad".toByteArray() else bytes
            copyAttachment(input.inputStream(), result, bytes.size.toLong())
        }
        assertEquals(2, calls)
        assertEquals("complete", result.toString())
    }

    @Test fun diskErrorsAreNotRetried() = runBlocking {
        var calls = 0
        val failed = runCatching {
            retryDownload(System.currentTimeMillis() + 60_000) {
                calls++
                val disk = object : OutputStream() {
                    override fun write(b: Int) = throw IOException("storage full")
                }
                copyAttachment(byteArrayOf(1).inputStream(), disk, 1)
            }
        }
        assertTrue(failed.exceptionOrNull() is IOException)
        assertEquals(1, calls)
    }

    @Test fun limitsRetriesAndHonorsExpiry() = runBlocking {
        for ((ttl, expected) in listOf(1_000L to 1, 60_000L to 4)) {
            var calls = 0
            val failure = runCatching {
                retryDownload(System.currentTimeMillis() + ttl) {
                    calls++
                    copyAttachment(byteArrayOf(1).inputStream(), ByteArrayOutputStream(), 2)
                }
            }
            assertTrue(failure.exceptionOrNull() is IOException)
            assertEquals(expected, calls)
        }
    }

    @Test fun cancellationStopsRetry() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var calls = 0
        val job = launch {
            retryDownload(System.currentTimeMillis() + 60_000) {
                calls++
                started.complete(Unit)
                copyAttachment(byteArrayOf(1).inputStream(), ByteArrayOutputStream(), 2)
            }
        }
        started.await()
        job.cancelAndJoin()
        assertEquals(1, calls)
    }

    @Test fun cancelledTransferClosesOutputBeforeCleanup() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).code(200).message("OK")
                .protocol(Protocol.HTTP_1_1).body(byteArrayOf(1).toResponseBody()).build()
        }.build()
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val closed = CompletableDeferred<Unit>()
        val job = launch {
            try {
                downloadAttachment(client, "https://example.invalid/test", System.currentTimeMillis() + 60_000, 1) {
                    object : OutputStream() {
                        override fun write(b: Int) {
                            started.complete(Unit)
                            check(release.await(10, TimeUnit.SECONDS))
                        }

                        override fun close() {
                            closed.complete(Unit)
                        }
                    }
                }
            } finally {
                assertTrue(closed.isCompleted)
            }
        }
        try {
            withTimeout(10_000) { started.await() }
            job.cancel()
            yield()
            assertTrue(!job.isCompleted)
        } finally {
            release.countDown()
            job.cancelAndJoin()
            client.dispatcher.executorService.shutdown()
        }
        assertTrue(closed.isCompleted)
    }

    @Test fun finalFlushFailureDoesNotRetryNetworkTransfer() = runBlocking {
        var attempts = 0
        val full = IOException("ENOSPC")
        val failure = runCatching {
            retryDownload(System.currentTimeMillis() + 60_000) {
                attempts++
                val output = object : ByteArrayOutputStream() {
                    override fun flush() = throw full
                }
                copyAttachment(byteArrayOf(1).inputStream(), output, 1)
            }
        }
        val error = failure.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(full.message, error?.message)
        assertEquals(1, attempts)
    }
}
