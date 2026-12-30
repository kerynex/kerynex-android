package io.github.kerynex.android.client

import io.github.kerynex.android.core.NotificationSession
import com.api.v1.RegisterTokenRequest
import com.api.v1.UnregisterTokenRequest
import com.shared.v1.PushPlatform
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PushApi @Inject constructor(
    private val apiClientFactory: ApiClientFactory,
    private val authApi: AuthApi,
    private val headers: RpcHeaders
) {
    // A worker or foreground event can run before session restoration finishes.
    private suspend fun pushEnabled(): Boolean {
        if (apiClientFactory.features.value == null) authApi.getClientConfig()
        return apiClientFactory.features.value?.push == true
    }

    suspend fun registerPushToken(token: String, session: NotificationSession) {
        if (token.isBlank() || !pushEnabled()) return
        apiClientFactory.createClients()
            .push
            .registerToken(
                request = RegisterTokenRequest.newBuilder()
                    .setDeviceId(apiClientFactory.currentConfig().deviceId)
                    .setToken(token)
                    .setPlatform(PushPlatform.PUSH_PLATFORM_FCM)
                    .build(),
                headers = headers.forNotification(session) ?: return
            )
            .requireMessage()
    }

    suspend fun unregisterPushToken() {
        if (!pushEnabled()) return
        apiClientFactory.createClients()
            .push
            .unregisterToken(
                request = UnregisterTokenRequest.newBuilder()
                    .setDeviceId(apiClientFactory.currentConfig().deviceId)
                    .build(),
                headers = headers.current()
            )
            .requireMessage()
    }
}
