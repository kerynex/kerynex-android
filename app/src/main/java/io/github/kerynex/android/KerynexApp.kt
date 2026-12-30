package io.github.kerynex.android

import android.app.Application
import android.content.res.Configuration
import android.util.Log
import io.github.kerynex.android.core.SyncManager
import io.github.kerynex.android.util.LocaleManager
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class KerynexApp : Application() {

    @Inject lateinit var syncManager: SyncManager
    @Inject lateinit var localeManager: LocaleManager

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        localeManager.refreshSelection()
    }

    override fun onCreate() {
        super.onCreate()
        localeManager.restoreLocale()

        appScope.launch {
            try {
                // Let MainActivity draw its first frame before restoring sync.
                delay(750)
                syncManager.initialize()
                if (syncManager.tryRestoreSession()) {
                    syncManager.startSession()
                }
            } catch (e: Exception) {
                Log.e("KerynexApp", "Failed to initialize app session", e)
            }
        }
    }
}
