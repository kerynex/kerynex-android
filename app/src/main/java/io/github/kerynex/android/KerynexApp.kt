package io.github.kerynex.android

import android.app.Application
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import io.github.kerynex.android.core.SyncManager
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.util.LocaleManager
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.*

@HiltAndroidApp
class KerynexApp : Application() {
  @Inject lateinit var storage: SecureStorage
  @Inject lateinit var sync: Provider<SyncManager>
  @Inject lateinit var localeManager: LocaleManager

  private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val main = Handler(Looper.getMainLooper())
  private val initialize = Runnable { restore.start() }
  private val restore = background.launch(start = CoroutineStart.LAZY) {
    try {
      if (!storage.hasTokens() && 0 >= storage.getCacheOwnerUserId()) {
        return@launch
      }
      sync.get()
        .run {
          initialize()
          if (tryRestoreSession()) {
            startSession()
          }
        }
    } catch (x: Throwable) {
      ensureActive()
      Log.e("KerynexApp", "Session restoration failed", x)
    }
  }

  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    localeManager.refreshSelection()
  }

  override fun onCreate() {
    super.onCreate()
    localeManager.restoreLocale()
    // A push or a worker can start this process without ever creating a window.
    main.postDelayed(initialize, 3000)
  }

  fun contentDrawn() {
    if (!restore.isCompleted) {
      Looper.myQueue()
        .addIdleHandler {
          main.removeCallbacks(initialize)
          restore.start()
          false
        }
    }
  }
}
