package io.github.kerynex.android.client

import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Test

class ApiClientFactoryTest {
    @Test
    fun mediaCallsHaveAnUploadFriendlyDeadline() {
        assertEquals(120.seconds, rpcTimeoutForPath("/api.v1.MediaService/PrepareUpload"))
        assertEquals(120.seconds, rpcTimeoutForPath("/api.v1.MediaService/CompleteUpload"))
    }

    @Test
    fun regularCallsRetainABoundedDeadline() {
        assertEquals(30.seconds, rpcTimeoutForPath("/api.v1.MessageService/ListMessages"))
    }
}
