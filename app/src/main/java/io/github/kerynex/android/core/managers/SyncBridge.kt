package io.github.kerynex.android.core.managers

import io.github.kerynex.android.client.GatewayClient
import io.github.kerynex.android.client.SyncEngine
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncBridge @Inject constructor(
    private val gatewayClient: GatewayClient,
    private val syncEngine: SyncEngine
) {
    fun connectGateway() {
        gatewayClient.connect()
    }

    suspend fun syncOnce() {
        syncEngine.fetchDifference()
    }

    fun stopSync() {
        gatewayClient.disconnect()
    }

    suspend fun coldStart(): Long = syncEngine.coldStart().toLong()

    fun getLocalSn(): Long = syncEngine.getLocalSn().toLong()

    fun clearLocalData() {
        syncEngine.clearLocalData()
    }

    fun resetSyncedData() {
        syncEngine.resetSyncedData()
    }
}
