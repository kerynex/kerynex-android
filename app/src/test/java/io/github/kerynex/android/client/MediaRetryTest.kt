package io.github.kerynex.android.client

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaRetryTest {
    @Test fun guardedRetrySharesOneBoundedBudgetAcrossFailures() = runBlocking {
        var attempts = 0
        retryStoragePut(System.currentTimeMillis() + 60_000, true) {
            when (++attempts) {
                1 -> 429 to null
                2 -> 502 to null
                3 -> 503 to null
                else -> 200 to null
            }
        }
        assertEquals(4, attempts)

        attempts = 0
        val result = runCatching {
            retryStoragePut(System.currentTimeMillis() + 60_000, true) {
                if (++attempts % 2 == 0) throw UploadInterrupted()
                503 to null
            }
        }
        assertTrue(result.isFailure)
        assertEquals(4, attempts)
    }

    @Test fun retriesOnlyExplicitThrottling() = runBlocking {
        var calls = 0
        retryStoragePut(System.currentTimeMillis() + 60_000, createOnly = false) {
            if (++calls == 1) 429 to null else 200 to null
        }
        assertEquals(2, calls)
    }

    @Test fun refusesUnsafeRetries() = runBlocking {
        for ((code, ttl, hint) in listOf(
            Triple(403, 60_000, null), Triple(412, 60_000, null),
            Triple(429, 1_000, null), Triple(429, 60_000, "90"),
            Triple(429, 60_000, "Fri, 01 Jan 2100 00:00:00 GMT"),
            Triple(0, 60_000, null)
        )) {
            var calls = 0
            val error = runCatching {
                retryStoragePut(System.currentTimeMillis() + ttl, createOnly = false) {
                    calls++
                    if (code == 0) throw IOException("connection closed")
                    code to hint
                }
            }.exceptionOrNull()
            assertTrue(error is IllegalStateException || error is IOException)
            assertEquals(1, calls)
        }
    }

    @Test fun cancelsPendingRetry() = runBlocking {
        var calls = 0
        val started = CompletableDeferred<Unit>()
        val job = launch {
            retryStoragePut(System.currentTimeMillis() + 60_000, createOnly = false) {
                calls++
                started.complete(Unit)
                429 to "10"
            }
        }
        started.await()
        job.cancelAndJoin()
        assertEquals(1, calls)
    }

    @Test fun guardedTransportRecoveryStopsOnConflict() = runBlocking {
        for (guard in listOf(false, true)) {
            var calls = 0
            val outcome = runCatching {
                retryStoragePut(System.currentTimeMillis() + 60_000, guard) {
                    if (++calls == 1) throw UploadInterrupted()
                    412 to null
                }
            }
            assertTrue(outcome.isFailure)
            assertEquals(if (guard) 2 else 1, calls)
        }
    }

    @Test fun guardedUploadNeverRetriesLocalIO() = runBlocking {
        var calls = 0
        val outcome = runCatching {
            retryStoragePut(System.currentTimeMillis() + 60_000, true) {
                calls++
                throw IOException("read failed")
            }
        }
        assertTrue(outcome.isFailure)
        assertEquals(1, calls)
    }
}
