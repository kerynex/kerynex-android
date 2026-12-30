package io.github.kerynex.android.core

import android.util.Log
import com.connectrpc.Code
import com.connectrpc.ConnectException
import kotlinx.coroutines.CancellationException
import io.github.kerynex.android.core.managers.SyncBridge
import io.github.kerynex.android.util.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncCoordinator @Inject constructor(
    private val syncBridge: SyncBridge,
    private val sessionManager: SessionManager,
    private val appEventBus: AppEventBus,
    private val notificationHelper: NotificationHelper,
    private val syncScheduler: SyncScheduler,
    private val messageSendScheduler: MessageSendScheduler,
    private val pushTokenRegistrar: PushTokenRegistrar,
    private val sessionBootstrapper: SessionBootstrapper
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var onForceLogout: (() -> Unit)? = null
    var activeConversationId: String?
        get() = notificationHelper.activeConversationId
        set(value) { notificationHelper.activeConversationId = value }

    fun initialize() {
        observeTokenRefresh()
        observeForceLogout()
        observeColdStartRequired()
    }

    fun startSession() {
        val login = sessionManager.currentLogin() ?: return
        val initialToken = sessionManager.currentAccessToken() ?: return
        scope.launch {
            var token = initialToken
            try {
                try {
                    startSync()
                } catch (error: ConnectException) {
                    if (error.code != Code.UNAUTHENTICATED) throw error
                    if (sessionManager.currentAccessToken() != token) return@launch
                    if (!sessionManager.refreshAccessToken()) throw error
                    token = sessionManager.currentAccessToken() ?: return@launch
                    startSync()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (sessionManager.currentAccessToken() != token) return@launch
                if (error is ConnectException && error.code == Code.UNAUTHENTICATED) {
                    appEventBus.emitForceLogout("Session expired", login)
                    return@launch
                }
                Log.w("KerynexSync", "Initial sync failed, scheduling retry", error)
                syncScheduler.enqueueImmediateSync()
            }
            if (sessionManager.currentAccessToken() != token) return@launch
            // WorkManager only pulls history. Start the socket even after an offline
            // launch so its reconnect loop can resume live updates for this session.
            syncBridge.connectGateway()
            syncScheduler.schedulePeriodicSync()
            messageSendScheduler.reschedulePending()
            pushTokenRegistrar.registerCurrentTokenIfAvailable()
        }
    }

    private suspend fun startSync() {
        if (syncBridge.getLocalSn() == 0L) runColdStart()
        syncBridge.syncOnce()
    }

    fun stopSession() {
        sessionManager.clearSession()
        finishLogout()
    }

    private fun finishLogout() {
        syncBridge.stopSync()
        notificationHelper.cancelAll()
        syncScheduler.cancelAll()
        messageSendScheduler.cancelAll()
        syncBridge.clearLocalData()
    }

    private fun observeTokenRefresh() {
        appEventBus.tokenRefreshed()
            .onEach { event ->
                sessionManager.saveTokens(
                    event.accessToken,
                    event.refreshToken,
                    event.expiresIn,
                    sessionManager.getUserId()
                )
            }
            .launchIn(scope)
    }

    private fun observeForceLogout() {
        appEventBus.forceLogout()
            .onEach { event ->
                if (event.login == null) {
                    stopSession()
                } else {
                    if (!sessionManager.clearIfCurrent(event.login)) return@onEach
                    finishLogout()
                }
                onForceLogout?.invoke()
            }
            .launchIn(scope)
    }

    private fun observeColdStartRequired() {
        appEventBus.coldStartRequired()
            .onEach {
                try {
                    syncBridge.resetSyncedData()
                    runColdStart()
                } catch (error: Exception) {
                    Log.w("KerynexSync", "Cold-start recovery failed", error)
                    syncScheduler.enqueueImmediateSync()
                }
            }
            .launchIn(scope)
    }

    private suspend fun runColdStart() {
        syncBridge.coldStart()
        sessionBootstrapper.hydrate()
        appEventBus.emitColdStartCompleted()
    }

}
