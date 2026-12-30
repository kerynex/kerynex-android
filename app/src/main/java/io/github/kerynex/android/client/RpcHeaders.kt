package io.github.kerynex.android.client

import io.github.kerynex.android.core.NotificationSession
import com.connectrpc.Headers
import io.github.kerynex.android.core.SecureStorage
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RpcHeaders @Inject constructor(
    private val secureStorage: SecureStorage
) {
    fun forNotification(session: NotificationSession): Headers? = synchronized(secureStorage) {
        if (session.matches(secureStorage)) current() else null
    }

    fun current(includeAuth: Boolean = true): Headers {
        val headers = linkedMapOf<String, List<String>>(
            "x-kerynex-device-id" to listOf(secureStorage.getDeviceId())
        )

        val accessToken = secureStorage.getAccessToken()
        if (includeAuth && !accessToken.isNullOrBlank()) {
            headers["Authorization"] = listOf("Bearer $accessToken")
        }

        return headers
    }
}
