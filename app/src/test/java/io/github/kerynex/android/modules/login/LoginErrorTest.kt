package io.github.kerynex.android.modules.login

import io.github.kerynex.android.core.CoreCode
import io.github.kerynex.android.core.CoreException
import io.github.kerynex.android.R
import io.github.kerynex.android.widgets.businessErrorResource
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
  fun structuredErrorsOverrideLegacyNamesAndUseOnlyKnownMetadata() {
    val detail = CoreException(CoreCode.UNAUTHENTICATED, "INVALID_PASSWORD", businessCode = 1102)
    assertEquals(R.string.login_limit_today, resource(detail))
    val invalid = CoreException(
      CoreCode.INVALID_ARGUMENT,
      null,
      businessCode = 1105,
      metadata = mapOf("attempts_remaining" to "1")
    )
    assertEquals(R.string.business_last_attempt, resource(invalid))
    val future = CoreException(CoreCode.UNKNOWN, "VERIFY_CODE_INVALID", businessCode = 99999)
    assertNull(future.businessErrorResource())
    assertNull(IllegalArgumentException("INVALID_PASSWORD")
      .businessErrorResource())
  }

  @Test
  fun distinguishesCooldownAndDailyLimit() {
    val cooldown = CoreException(CoreCode.RESOURCE_EXHAUSTED, "VERIFY_CODE_RATE_LIMITED")
    val daily = CoreException(CoreCode.RESOURCE_EXHAUSTED, "VERIFY_CODE_DAILY_LIMIT")
    assertEquals(R.string.login_try_later, resource(cooldown))
    assertEquals(R.string.login_limit_today, resource(daily))
  }
}
