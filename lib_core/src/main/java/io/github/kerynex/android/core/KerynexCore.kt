package io.github.kerynex.android.core

import io.github.kerynex.android.client.ApiClientFactory
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow

data class CoreConfiguration(val baseURL: String, val gatewayURL: String, val version: String)

@Singleton
class KerynexCore @Inject constructor(
  clients: ApiClientFactory,
  private val push: PushTokenRegistrar
) {
  val features: StateFlow<ServiceFeatures?> = clients.features
  val pushConfigured: Boolean get() = push.isConfigured
}
