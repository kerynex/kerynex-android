package io.github.kerynex.android

import android.app.Application
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import dagger.hilt.android.HiltAndroidApp
import io.github.kerynex.android.core.AppPreferences
import io.github.kerynex.android.core.SyncManager
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.util.LocaleManager
import io.github.kerynex.android.widgets.EmojiImages
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.*

@HiltAndroidApp
class KerynexApp : Application() {
  @Inject lateinit var storage: SecureStorage
  @Inject lateinit var sync: Provider<SyncManager>
  @Inject lateinit var localeManager: LocaleManager
  @Inject lateinit var preferences: AppPreferences

  internal lateinit var themeReady: Deferred<Unit>
    private set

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
    // Android may restore the scanner or a mini app before the launcher.
    themeReady = background.async(Dispatchers.Main.immediate) {
      val dark = preferences.currentSettings().nightMode ?: return@async
      applyNightMode(dark)
    }
    // A push or a worker can start this process without ever creating a window.
    main.postDelayed(initialize, 3000)
  }

  private fun applyNightMode(dark: Boolean) {
    val mode = if (dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
    AppCompatDelegate.setDefaultNightMode(mode)
  }

  internal fun changeNightMode(dark: Boolean): Deferred<Unit> {
    applyNightMode(dark)
    // A rotation or an immediate exit may outlive the launcher that initiated this write.
    return background.async { preferences.setNightMode(dark) }
  }

  fun contentDrawn() {
    if (!restore.isCompleted) {
      Looper.myQueue()
        .addIdleHandler {
          main.removeCallbacks(initialize)
          restore.start()
          // Warm only the Unicode index. PNG decoding still waits for a visible glyph.
          EmojiImages.load(this)
          false
        }
    }
  }
}
