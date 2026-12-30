package io.github.kerynex.android.client

import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RpcHeaders @Inject constructor(
  private val secureStorage: SecureStorage
) {
  fun forNotification(session: NotificationSession): Map<String, List<String>>? = synchronized(secureStorage) {
    if (session.matches(secureStorage)) current() else null
  }

  internal fun forSession(session: NotificationSession?): Map<String, List<String>> =
    if (null == session) current() else checkNotNull(forNotification(session))

  fun current(includeAuth: Boolean = true): Map<String, List<String>> {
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
