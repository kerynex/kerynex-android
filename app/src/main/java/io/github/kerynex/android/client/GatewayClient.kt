package io.github.kerynex.android.client

import io.github.kerynex.android.core.EndpointUrls
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import android.util.Log
import com.connectrpc.Code
import com.connectrpc.ConnectException
import dagger.hilt.android.qualifiers.ApplicationContext
import com.api.v1.AuthRequest
import com.api.v1.ClientFrame
import com.api.v1.ClientFrameType
import com.api.v1.HeartbeatPing
import com.api.v1.ServerFrame
import com.api.v1.ServerFrameType
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GatewayClient @Inject constructor(
    @ApplicationContext context: Context,
    private val apiClientFactory: ApiClientFactory,
    private val authApi: AuthApi,
    private val deviceInfoFactory: DeviceInfoFactory,
    private val secureStorage: SecureStorage,
    private val syncEngine: SyncEngine,
    private val appEventBus: AppEventBus
) {
    private companion object {
        const val HEARTBEAT_INTERVAL_MS = 30_000L
        const val HEARTBEAT_TIMEOUT_MS = 10_000L
        const val PONG_GLOBAL_TIMEOUT_MS = 90_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(Duration.ofSeconds(15))
        .readTimeout(Duration.ZERO)
        .build()

    private val requestId = AtomicLong(0)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var observer: RouteObserver? = null
    private var webSocket: WebSocket? = null
    private var socketLogin: NotificationSession? = null
    private var socketToken: String? = null
    private var heartbeatJob: Job? = null
    private var timeoutJob: Job? = null
    private var reconnectJob: Job? = null
    private var differenceJob: Job? = null
    private var reconnectCount = 0
    private var lastPongAt = 0L
    private var wasReconnecting = false
    private var active = false

    // Socket callbacks, default route notifications and timers run on different threads.
    // Publish the replacement and retire its predecessor under the same lock.
    @Synchronized
    fun connect() {
        val config = apiClientFactory.currentConfig()
        val wsUrl = runCatching { EndpointUrls.gatewayFor(config.apiBaseUrl, config.wsUrl) }
            .getOrElse {
                disconnect()
                Log.w("KerynexGateway", "Rejected an invalid gateway")
                return
            }
        active = true
        observeRoute()
        cleanupSocket()
        appEventBus.emitConnecting()
        Log.i("KerynexGateway", "Connecting")
        val request = Request.Builder().url(wsUrl).build()
        val socket = okHttpClient.newWebSocket(request, Listener())
        webSocket = socket
        armTimeout(socket, 30_000L)
    }

    @Synchronized
    fun disconnect() {
        active = false
        val previous = observer
        observer = null
        if (previous != null) runCatching { connectivity?.unregisterNetworkCallback(previous) }
        cleanupSocket()
        reconnectCount = 0
        wasReconnecting = false
        appEventBus.emitDisconnected()
    }

    private fun observeRoute() {
        val manager = connectivity ?: return
        if (observer != null) return
        try {
            val callback = RouteObserver(manager.activeNetwork)
            manager.registerDefaultNetworkCallback(callback)
            observer = callback
        } catch (_: RuntimeException) {
            Log.w("KerynexGateway", "Network observation unavailable, using heartbeat recovery")
        }
    }

    private inner class RouteObserver(initial: Network?) : ConnectivityManager.NetworkCallback() {
        private val route = GatewayRoute(initial)

        override fun onLost(network: Network) {
            synchronized(this@GatewayClient) {
                if (observer === this) route.lost(network)
            }
        }

        override fun onAvailable(network: Network) {
            synchronized(this@GatewayClient) {
                if (observer !== this || !route.available(network)) return
                apiClientFactory.discardIdleConnections()
                wasReconnecting = true
                reconnectCount = 0
                connect()
            }
        }
    }

    private fun armTimeout(socket: WebSocket, duration: Long) {
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(duration)
            synchronized(this@GatewayClient) {
                if (timeoutJob === coroutineContext[Job]) recover(socket)
            }
        }
    }

    private fun sendAuth(socket: WebSocket) {
        val token = synchronized(secureStorage) {
            socketLogin = NotificationSession.current(secureStorage)
            secureStorage.getAccessToken().also { socketToken = it }
        }
        if (socketLogin == null || token.isNullOrBlank()) {
            disconnect()
            return
        }

        val frame = ClientFrame.newBuilder()
            .setRequestId(nextRequestId())
            .setType(ClientFrameType.CLIENT_FRAME_TYPE_AUTH_REQUEST)
            .setAuthRequest(
                AuthRequest.newBuilder()
                    .setToken(token)
                    .setDeviceInfo(deviceInfoFactory.create())
                    .build()
            )
            .build()

        socket.send(frame.toByteArray().toByteString())
    }

    private fun sendPing(socket: WebSocket) {
        val now = SystemClock.elapsedRealtime()
        if (lastPongAt > 0 && now - lastPongAt > PONG_GLOBAL_TIMEOUT_MS) {
            recover(socket)
            return
        }

        val frame = ClientFrame.newBuilder()
            .setRequestId(nextRequestId())
            .setType(ClientFrameType.CLIENT_FRAME_TYPE_HEARTBEAT_PING)
            .setHeartbeatPing(HeartbeatPing.getDefaultInstance())
            .build()

        if (socket.send(frame.toByteArray().toByteString())) {
            armTimeout(socket, HEARTBEAT_TIMEOUT_MS)
        } else {
            recover(socket)
        }
    }

    private fun handleFrame(frame: ServerFrame, socket: WebSocket) {
        when (frame.type) {
            ServerFrameType.SERVER_FRAME_TYPE_AUTH_RESPONSE -> handleAuthResponse(frame, socket)
            ServerFrameType.SERVER_FRAME_TYPE_HEARTBEAT_PONG -> {
                lastPongAt = SystemClock.elapsedRealtime()
                timeoutJob?.cancel()
                timeoutJob = null
            }
            ServerFrameType.SERVER_FRAME_TYPE_UPDATE -> {
                if (frame.hasUpdate()) {
                    scope.launch {
                        syncEngine.processGatewayUpdate(frame.update, isPush = true)
                    }
                }
            }
            ServerFrameType.SERVER_FRAME_TYPE_ERROR -> {
                if (frame.hasError()) {
                    Log.w("KerynexGateway", "Server error: ${frame.error.error.errorName}")
                    if (frame.error.fatal) {
                        if (frame.error.error.errorName == "CONNECTION_REPLACED") {
                            val login = socketLogin
                            disconnect()
                            if (login != null && login.matches(secureStorage)) {
                                appEventBus.emitForceLogout("Login revoked", login)
                            }
                        } else {
                            recover(socket)
                        }
                    }
                }
            }
            ServerFrameType.SERVER_FRAME_TYPE_UNSPECIFIED,
            ServerFrameType.UNRECOGNIZED -> Unit
        }
    }

    private fun handleAuthResponse(frame: ServerFrame, socket: WebSocket) {
        if (frame.hasAuthResponse() && frame.authResponse.success) {
            timeoutJob?.cancel()
            timeoutJob = null
            val shouldFetchDifference = wasReconnecting
            wasReconnecting = false
            reconnectCount = 0
            lastPongAt = SystemClock.elapsedRealtime()
            appEventBus.emitConnected()
            startHeartbeat(socket)
            if (shouldFetchDifference) {
                differenceJob = scope.launch {
                    var attempt = 0
                    while (true) {
                        try {
                            syncEngine.fetchDifference()
                            return@launch
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            if (error is ConnectException && error.code == Code.UNAUTHENTICATED) {
                                recover(socket)
                                return@launch
                            }
                            Log.w("KerynexGateway", "Retrying difference sync after reconnect")
                            delay(gatewayRetryDelayMillis(attempt++))
                        }
                    }
                }
            }
            return
        }

        // Retire the rejected socket before starting refresh. Its close callback
        // can arrive before the HTTP response and must not cancel this decision.
        val login = socketLogin ?: return recover(socket)
        val rejected = socketToken ?: return recover(socket)
        cleanupSocket()
        appEventBus.emitReconnecting()
        wasReconnecting = true
        reconnectJob = scope.launch {
            val invalid = try {
                !authApi.refreshAccessToken(login, rejected)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                error is ConnectException && error.code == Code.UNAUTHENTICATED
            }
            val retry = synchronized(this@GatewayClient) {
                if (!active || reconnectJob !== coroutineContext[Job]) return@launch
                if (!login.matches(secureStorage)) return@launch
                if (invalid && rejected == secureStorage.getAccessToken()) {
                    disconnect()
                    appEventBus.emitForceLogout("Session expired", login)
                    return@launch
                }
                if (rejected != secureStorage.getAccessToken()) 0L else gatewayRetryDelayMillis(reconnectCount++)
            }
            delay(retry)
            synchronized(this@GatewayClient) {
                if (active && reconnectJob === coroutineContext[Job] && login.matches(secureStorage)) connect()
            }
        }
    }

    private fun startHeartbeat(socket: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (true) {
                delay(HEARTBEAT_INTERVAL_MS)
                synchronized(this@GatewayClient) {
                    if (webSocket !== socket) return@launch
                    sendPing(socket)
                }
            }
        }
    }

    @Synchronized
    private fun recover(socket: WebSocket) {
        if (!active || webSocket !== socket) return
        cleanupSocket()
        appEventBus.emitReconnecting()
        wasReconnecting = true
        val delayMs = gatewayRetryDelayMillis(reconnectCount)
        reconnectCount += 1
        reconnectJob = scope.launch {
            delay(delayMs)
            synchronized(this@GatewayClient) {
                if (active && reconnectJob === coroutineContext[Job]) connect()
            }
        }
    }

    private fun cleanupSocket() {
        differenceJob?.cancel()
        differenceJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        timeoutJob?.cancel()
        timeoutJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        lastPongAt = 0L
        val previous = webSocket
        webSocket = null
        socketLogin = null
        socketToken = null
        previous?.cancel()
    }

    private fun nextRequestId(): Long = requestId.incrementAndGet()

    private inner class Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(this@GatewayClient) {
                if (this@GatewayClient.webSocket === webSocket) sendAuth(webSocket)
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            val frame = runCatching { ServerFrame.parseFrom(bytes.toByteArray()) }.getOrElse {
                Log.w("KerynexGateway", "Failed to decode server frame")
                return
            }
            synchronized(this@GatewayClient) {
                if (this@GatewayClient.webSocket === webSocket) handleFrame(frame, webSocket)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = recover(webSocket)

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = recover(webSocket)

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = recover(webSocket)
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
