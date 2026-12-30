package io.github.kerynex.android.modules.login

import io.github.kerynex.android.core.CoreCode
import io.github.kerynex.android.core.CoreException
import io.github.kerynex.android.R
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class LoginErrorTest {
  private fun resource(error: Throwable) = loginErrorResource(error, R.string.login_password_failed)

  @Test
  fun hidesRawServerErrors() {
    val rejection = CoreException(CoreCode.UNAUTHENTICATED, "INVALID_PASSWORD")
    assertEquals(R.string.login_password_failed, resource(rejection))
    assertEquals(R.string.login_password_failed, resource(IllegalStateException("unexpected response")))
    assertEquals(R.string.login_request_failed, resource(IOException("connection lost")))
  }

  @Test
  fun distinguishesCooldownAndDailyLimit() {
    val cooldown = CoreException(CoreCode.RESOURCE_EXHAUSTED, "VERIFY_CODE_RATE_LIMITED")
    val daily = CoreException(CoreCode.RESOURCE_EXHAUSTED, "VERIFY_CODE_DAILY_LIMIT")
    assertEquals(R.string.login_try_later, resource(cooldown))
    assertEquals(R.string.login_limit_today, resource(daily))
  }
}
