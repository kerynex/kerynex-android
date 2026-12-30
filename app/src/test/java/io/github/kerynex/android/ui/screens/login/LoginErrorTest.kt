package io.github.kerynex.android.ui.screens.login

import com.connectrpc.Code
import com.connectrpc.ConnectException
import io.github.kerynex.android.R
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class LoginErrorTest {
    private fun resource(error: Throwable) = loginErrorResource(error, R.string.login_password_failed)

    @Test
    fun hidesRawServerErrors() {
        val rejection = ConnectException(Code.UNAUTHENTICATED, "INVALID_PASSWORD", null, emptyMap())
        assertEquals(R.string.login_password_failed, resource(rejection))
        assertEquals(R.string.login_password_failed, resource(IllegalStateException("unexpected response")))
        assertEquals(R.string.login_request_failed, resource(IOException("connection lost")))
    }

    @Test
    fun distinguishesCooldownAndDailyLimit() {
        val cooldown = ConnectException(Code.RESOURCE_EXHAUSTED, "VERIFY_CODE_RATE_LIMITED", null, emptyMap())
        val daily = ConnectException(Code.RESOURCE_EXHAUSTED, "VERIFY_CODE_DAILY_LIMIT", null, emptyMap())
        assertEquals(R.string.login_try_later, resource(cooldown))
        assertEquals(R.string.login_limit_today, resource(daily))
    }
}
