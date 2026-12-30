package io.github.kerynex.android.core

import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject

private val tickets = AtomicLong()

internal fun callNative(request: JSONObject): JSONObject = KerynexNative.call(0L, request)

internal suspend fun requestNative(request: JSONObject): JSONObject = suspendCancellableCoroutine { continuation ->
  val ticket = tickets.incrementAndGet()
  continuation.invokeOnCancellation { KerynexNative.cancel(ticket) }
  Dispatchers.IO.dispatch(EmptyCoroutineContext) {
    if (continuation.isActive) {
      try {
        continuation.resume(KerynexNative.call(ticket, request))
      } catch (x: Throwable) {
        continuation.resumeWithException(x)
      }
    }
  }
}
