package io.github.kerynex.android.core.managers

import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.client.PushApi
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PushManager @Inject constructor(
    private val pushApi: PushApi
) {
    suspend fun registerPushToken(token: String, session: NotificationSession) =
        pushApi.registerPushToken(token, session)

    suspend fun unregisterPushToken() = pushApi.unregisterPushToken()
}
