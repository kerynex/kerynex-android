package io.github.kerynex.android.service

import android.annotation.SuppressLint
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import io.github.kerynex.android.core.SyncScheduler
import io.github.kerynex.android.util.NotificationHelper
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

// Firebase reports the installation ID through onRegistered.
@SuppressLint("MissingFirebaseInstanceTokenRefresh")
@AndroidEntryPoint
class KerynexFirebaseService : FirebaseMessagingService() {
    @Inject lateinit var notifications: NotificationHelper
    @Inject lateinit var syncScheduler: SyncScheduler

    override fun onRegistered(installationId: String) {
        if (installationId.isNotBlank()) notifications.enqueue(mapOf("type" to "register", "registration" to installationId))
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (notifications.receivePush(message.data)) syncScheduler.enqueueImmediateSync()
    }
}
