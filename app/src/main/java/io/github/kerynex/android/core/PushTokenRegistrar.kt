package io.github.kerynex.android.core

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.kerynex.android.client.ApiClientFactory
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PushTokenRegistrar @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clients: ApiClientFactory,
    private val secureStorage: SecureStorage
) {
    fun registerCurrentTokenIfAvailable() {
        if (!secureStorage.hasTokens() || clients.features.value?.push == false) return
        if (FirebaseApp.getApps(context).none { it.name == FirebaseApp.DEFAULT_APP_NAME }) {
            Log.d(TAG, "Firebase is not configured; skipping FCM registration")
            return
        }
        FirebaseMessaging.getInstance().register()
            .addOnFailureListener { Log.w(TAG, "FCM registration failed") }
    }

    private companion object {
        const val TAG = "KerynexPush"
    }
}
