package io.github.kerynex.android.client

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Base64
import android.util.Log
import com.api.v1.ServerFrame
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.BusinessError
import io.github.kerynex.android.core.CoreCode
import io.github.kerynex.android.core.CoreException
import io.github.kerynex.android.core.EndpointURLs
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.callNative
import io.github.kerynex.android.core.requestNative
import io.github.kerynex.android.local.LocalDataStore
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.*
import org.json.JSONObject

@Singleton
class GatewayClient @Inject constructor(
  @ApplicationContext context: Context,
  private val apiClientFactory: ApiClientFactory,
  private val authApi: AuthApi,
  private val deviceInfoFactory: DeviceInfoFactory,
  private val secureStorage: SecureStorage,
  private val syncEngine: SyncEngine,
  private val messageApi: MessageApi,
  private val store: LocalDataStore,
  private val appEventBus: AppEventBus
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val connectivity = context.getSystemService(ConnectivityManager::class.java)
  private val ids = AtomicLong()
  private var observer: RouteObserver? = null
  private var connection: Job? = null

  @Synchronized
  fun connect() {
    observeRoute()
    replace(false)
  }

  private fun replace(recover: Boolean) {
    connection?.cancel()
    appEventBus.emitConnecting()
    connection = scope.launch {
      val login = NotificationSession.current(secureStorage) ?: return@launch
      val config = apiClientFactory.currentConfig()
      val url = runCatching { EndpointURLs.gatewayFor(config.apiBaseURL, config.wsURL) }
        .getOrNull()
      if (null == url) {
        appEventBus.emitDisconnected()
        return@launch
      }
      var catchUp = recover
      var attempt = 0
      while (isActive && login.matches(secureStorage)) {
        val token = secureStorage.getAccessToken()
          ?.takeIf { it.isNotEmpty() } ?: return@launch
        val key = ids.incrementAndGet()
        val poll = JSONObject()
          .put("op", "gateway")
          .put("key", key)
        var recovery: Job? = null
        var refresh = false
        var revoked = false
        try {
          val start = JSONObject(poll.toString())
            .put("start", true)
            .put("url", url)
            .put("token", token)
            .put("device", Base64.encodeToString(deviceInfoFactory.create()
              .toByteArray(), Base64.NO_WRAP))
          var event = requestNative(start)
          while (isActive && login.matches(secureStorage)) {
            when (val kind = event.getString("event")) {
              "ready"      -> {
                appEventBus.emitConnected()
                val resetting = catchUp && syncEngine.fetchDifference()
                // Recovery can span many conversations. Keep reading the socket in the meantime.
                recovery?.cancel()
                if (!resetting) {
                  recovery = launch {
                    try {
                      recoverStreams(messageApi, store, secureStorage, login)
                    } catch (x: Throwable) {
                      ensureActive()
                      Log.w("KerynexGateway", "Stream recovery unavailable")
                    }
                  }
                }
                catchUp = false
                attempt = 0
              }
              "retry"      -> {
                recovery?.cancel()
                catchUp = true
                appEventBus.emitReconnecting()
              }
              "update"     -> {
                val bytes = Base64.decode(event.getString("payload"), Base64.DEFAULT)
                syncEngine.processGatewayUpdate(ServerFrame.parseFrom(bytes).update, isPush = true, session = login)
              }
              "authFailed",
              "failure"    -> {
                val code = event.optInt("businessCode")
                val business = BusinessError.resolve(code, event.optString("reason"))
                val denied = "authFailed" == kind
                if (denied || event.optBoolean("fatal")) {
                  revoked = BusinessError.CONNECTION_REPLACED == business
                  refresh = !revoked && (denied || BusinessError.INVALID_TOKEN == business || BusinessError.TOKEN_EXPIRED == business)
                  break
                }
                Log.w("KerynexGateway", "Nonfatal frame error $code")
              }
              else         -> break
            }
            event = requestNative(poll)
          }
        } catch (x: Throwable) {
          ensureActive()
          refresh = x is CoreException && CoreCode.UNAUTHENTICATED == x.code
        } finally {
          recovery?.cancel()
          callNative(JSONObject()
            .put("op", "disconnect")
            .put("key", key))
        }
        ensureActive()
        if (!login.matches(secureStorage)) {
          return@launch
        }
        appEventBus.emitReconnecting()
        catchUp = true
        if (refresh) {
          revoked = try {
            !authApi.refreshAccessToken(login, token)
          } catch (x: Throwable) {
            ensureActive()
            x is CoreException && CoreCode.UNAUTHENTICATED == x.code
          }
        }
        if (token != secureStorage.getAccessToken()) {
          continue
        }
        if (revoked) {
          synchronized(this@GatewayClient) {
            if (isActive && login.matches(secureStorage) && token == secureStorage.getAccessToken()) {
              disconnect()
              appEventBus.emitForceLogout("session_expired", login)
            }
          }
          return@launch
        }
        delay(gatewayRetryDelayMillis(attempt).milliseconds)
        ++attempt
      }
    }
  }

  @Synchronized
  fun disconnect() {
    connection?.cancel()
    connection = null
    observer?.let { runCatching { connectivity?.unregisterNetworkCallback(it) } }
    observer = null
    appEventBus.emitDisconnected()
  }

  private fun observeRoute() {
    val manager = connectivity ?: return
    if (null != observer) {
      return
    }
    try {
      val callback = RouteObserver(this, manager.activeNetwork)
      manager.registerDefaultNetworkCallback(callback)
      observer = callback
    } catch (x: Throwable) {
      Log.w("KerynexGateway", "Network observation unavailable")
    }
  }

  private class RouteObserver(client: GatewayClient, initial: Network?) : ConnectivityManager.NetworkCallback() {
    private val owner = java.lang.ref.WeakReference(client)
    private val route = GatewayRoute(initial)

    override fun onLost(network: Network) {
      val client = owner.get() ?: return
      synchronized(client) {
        if (client.observer === this) {
          route.lost(network)
        }
      }
    }

    override fun onAvailable(network: Network) {
      val client = owner.get() ?: return
      synchronized(client) {
        if (client.observer === this && route.available(network)) {
          val factory = client.apiClientFactory
          client.scope.launch { factory.discardIdleConnections() }
          client.replace(true)
        }
      }
    }
  }
}

// A delayed loss for a previous network must not invalidate the current route.
internal class GatewayRoute<T : Any>(private var current: T?) {
    fun lost(network: T) {
        if (network == current) current = null
    }

    fun available(network: T): Boolean {
        if (network == current) return false
        current = network
        return true
    }
}

// Bound the exponent before shifting, including during extended outages.
internal fun gatewayRetryDelayMillis(attempt: Int): Long =
    (1_000L shl attempt.coerceIn(0, 5)).coerceAtMost(30_000L)
