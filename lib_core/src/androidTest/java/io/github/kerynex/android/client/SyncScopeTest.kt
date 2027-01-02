package io.github.kerynex.android.client

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kerynex.android.core.SecureStorage
import org.junit.Assert.assertEquals
import org.junit.Test
import io.github.kerynex.android.core.NotificationSession

class SyncScopeTest {
  @Test fun progressSurvivesRefreshButNeverFollowsAnAccountSwitch() {
    val target = InstrumentationRegistry.getInstrumentation().targetContext
    val isolated = object : ContextWrapper(target) {
      override fun getDatabasePath(name: String) = target.getDatabasePath("scope_test_$name")
      override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        super.getSharedPreferences("scope_test_$name", mode)
    }
    val storage = SecureStorage(isolated)
    val data = io.github.kerynex.android.local.LocalDataStore(isolated)
    val state = SyncStateStore(isolated, storage, data)
    try {
      storage.clearTokens()
      storage.saveTokens("first", "one", 60, 21)
      val first = requireNotNull(NotificationSession.current(storage))
      val headers = RpcHeaders(storage)
      val original = checkNotNull(headers.forNotification(first))
      state.setLocalSn(75)
      storage.saveTokens("refreshed", "two", 60, 21)
      assertEquals(75, SyncStateStore(isolated, storage, data)
        .getLocalSn())
      assertEquals(true, first.matches(storage))
      org.junit.Assert.assertNotEquals(original, headers.forNotification(first))
      var sent = 0
      val stale = kotlinx.coroutines.runBlocking {
        runCatching {
          retryWorkspace {
            headers.forSession(first)
            sent++
            storage.saveTokens("next", "second", 60, 21, newLogin = true)
            throw io.github.kerynex.android.core.CoreException(io.github.kerynex.android.core.CoreCode.UNAVAILABLE, null)
          }
        }
      }
      assertEquals(true, stale.exceptionOrNull() is IllegalStateException)
      assertEquals(1, sent)
      assertEquals(false, first.matches(storage))
      org.junit.Assert.assertNull(headers.forNotification(first))
      state.setLocalSn(76, first.id)
      assertEquals(0, state.getLocalSn())
      storage.clearTokens()
      storage.saveTokens("another", "three", 60, 21)
      assertEquals(0, state.getLocalSn())
      state.setLocalSn(12)
      storage.saveTokens("other", "four", 60, 22)
      assertEquals(0, state.getLocalSn())
      storage.clearTokens()
      state.clearCurrentUser()
      assertEquals(0, state.getLocalSn())
    } finally {
      storage.clearTokens()
      state.clearCurrentUser()
      data.close()
    }
  }
}
