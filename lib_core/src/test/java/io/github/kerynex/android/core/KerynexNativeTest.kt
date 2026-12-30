package io.github.kerynex.android.core

import android.app.Application
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// JNI libraries can only belong to one class loader. Share the database tests' sandbox.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class KerynexNativeTest {
  @Test
  fun unknownOperationReturnsCoreError() {
    val failure = assertThrows(CoreException::class.java) {
      runBlocking {
        requestNative(JSONObject()
          .put("op", "unknown"))
      }
    }
    assertEquals(CoreCode.UNAVAILABLE, failure.code)
  }

  @Test
  fun lateCancellationDoesNotAffectNextRequest() {
    val request = JSONObject()
      .put("op", "sequence")
      .put("current", 2)
      .put("incoming", 3)
    val ticket = Long.MIN_VALUE
    KerynexNative.call(ticket, request)
    KerynexNative.cancel(ticket)
    assertEquals("APPLY", callNative(request)
      .getString("decision"))
  }
}
