package io.github.kerynex.android.client

import io.github.kerynex.android.core.CoreConfiguration
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.ServiceFeatures
import io.github.kerynex.android.core.callNative
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

@Singleton
class ApiClientFactory @Inject constructor(
  private val secureStorage: SecureStorage,
  private val defaults: CoreConfiguration
) {
  private val featureState = MutableStateFlow<ServiceFeatures?>(null)
  val features = featureState.asStateFlow()

  fun updateFeatures(api: String, features: ServiceFeatures) {
    if (currentConfig().apiBaseURL == api) featureState.value = features
  }

  fun currentConfig(): EndpointConfig {
    return EndpointConfig(
      apiBaseURL = secureStorage.getApiBaseURL() ?: defaults.baseURL,
      wsURL = secureStorage.getWsURL() ?: defaults.gatewayURL,
      deviceId = secureStorage.getDeviceId()
    )
  }

  // Idle HTTP connections can still point to the previous default network.
  // Leave in-flight calls alone, especially non-idempotent sends.
  fun discardIdleConnections() {
    callNative(JSONObject()
      .put("op", "reset"))
  }

  internal fun createClients() = ApiClients(currentConfig().apiBaseURL)
}

internal fun rpcTimeoutForPath(path: String): Duration =
  if (path.contains("MediaService")) MEDIA_RPC_TIMEOUT else DEFAULT_RPC_TIMEOUT

private val DEFAULT_RPC_TIMEOUT = 30.seconds
private val MEDIA_RPC_TIMEOUT = 120.seconds
