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
  internal val reviews: io.github.kerynex.android.client.TaskApi,
  internal val conversations: io.github.kerynex.android.core.managers.ConversationManager,
  internal val workspace: io.github.kerynex.android.client.WorkspaceApi,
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

  // Polling must never consume the user's one-shot decision slot.
  internal fun observeReview(
    item: io.github.kerynex.android.client.ActionReview,
    active: () -> Boolean,
    failed: () -> Unit,
    changed: (io.github.kerynex.android.client.ActionReview) -> Unit
  ) = scope.launch {
    val session = login ?: return@launch
    while (session.matches(storage)) {
      kotlinx.coroutines.delay(3000)
      if (!active()) continue
      val latest = try {
        withContext(Dispatchers.IO) { reviews.load(session, item.id) }
      } catch (_: Exception) {
        ensureActive()
        if (active() && session.matches(storage)) failed()
        return@launch
      }
      if (latest.version != item.version && active() && session.matches(storage)) {
        changed(latest)
        return@launch
      }
    }
  }

  internal fun observeWorkspace(active: () -> Boolean, check: suspend (NotificationSession) -> Boolean,
    dismiss: () -> Unit) = scope.launch {
    val session = login ?: return@launch
    while (true) {
      kotlinx.coroutines.delay(4000)
      if (!active() || !session.matches(storage)) {
        dismiss()
        return@launch
      }
      val same = try { withContext(Dispatchers.IO) { check(session) } } catch (_: Exception) {
        ensureActive()
        false
      }
      if (!same || !session.matches(storage)) {
        dismiss()
        return@launch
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
