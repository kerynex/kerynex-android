package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.client.SafetyApi
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.SyncManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SafetyPresenter @Inject constructor(
  private val api: SafetyApi,
  private val storage: SecureStorage,
  private val sync: SyncManager
) : Presenter() {
  private val login = NotificationSession.current(storage)
  private var busy = false

  fun <T> request(task: suspend SafetyApi.(NotificationSession) -> T, failed: () -> Unit, done: (T) -> Unit) {
    val session = login ?: return failed()
    if (busy || !session.matches(storage)) return
    busy = true
    scope.launch {
      try {
        val result = withContext(Dispatchers.IO) { api.task(session) }
        busy = false
        if (session.matches(storage)) done(result)
      } catch (error: Exception) {
        busy = false
        ensureActive()
        if (session.matches(storage)) failed()
      }
    }
  }

  fun clearSession() {
    val session = login ?: return
    if (session.matches(storage)) {
      sync.stopSession(session)
      if (session.matches(storage)) storage.clearTokens()
    }
  }
}
