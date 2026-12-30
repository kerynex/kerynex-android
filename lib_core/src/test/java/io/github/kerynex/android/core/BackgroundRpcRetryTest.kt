package io.github.kerynex.android.core

import io.github.kerynex.android.core.CoreCode
import io.github.kerynex.android.core.CoreException
import java.net.SocketException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundRpcRetryTest {
  @Test
  fun unavailableIsRetryable() {
    assertTrue(CoreException(CoreCode.UNAVAILABLE, "unavailable")
      .isRetryableBackgroundRpcError())
  }

  @Test
  fun nestedSocketFailureIsRetryable() {
    val error = CoreException(
      CoreCode.UNKNOWN,
      "socket closed",
      SocketException("Socket closed"),
    )

    assertTrue(error.isRetryableBackgroundRpcError())
  }

  @Test
  fun authenticationFailureIsNotRetryable() {
    assertFalse(
      CoreException(CoreCode.UNAUTHENTICATED, "expired")
        .isRetryableBackgroundRpcError()
    )
  }
}
