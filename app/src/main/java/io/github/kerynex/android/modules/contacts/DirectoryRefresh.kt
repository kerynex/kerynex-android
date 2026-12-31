package io.github.kerynex.android.modules.contacts

import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.ConnectionStatus
import io.github.kerynex.android.core.KerynexError
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.withContext

internal enum class DirectoryPhase { LOADING, READY, FAILED }

internal data class DirectoryState<T>(val items: List<T>, val phase: DirectoryPhase)

internal class DirectoryRefresh(
  scope: CoroutineScope,
  private val appEventBus: AppEventBus,
  private val storage: SecureStorage
) {
  private val login = scope.async(Dispatchers.IO) { NotificationSession.current(storage) }
  private val peopleRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
  val peopleUpdates = merge(
    peopleRefresh,
    appEventBus.contactsUpdated()
      .map { Unit }
  )

  fun refreshContacts() {
    peopleRefresh.tryEmit(Unit)
  }

  fun refreshes(changes: Flow<Unit>, load: suspend (NotificationSession) -> Unit): Flow<DirectoryPhase> = merge(
    changes,
    appEventBus.coldStartCompleted()
      .map { Unit },
    appEventBus.connectionStatus
      .drop(1)
      .filter { ConnectionStatus.CONNECTED == it }
      .map { Unit }
  )
    .onStart { emit(Unit) }
    .conflate()
    .transform {
      emit(DirectoryPhase.LOADING)
      emit(execute(load))
    }

  suspend fun execute(load: suspend (NotificationSession) -> Unit): DirectoryPhase = withContext(Dispatchers.IO) {
    var session: NotificationSession? = null
    try {
      session = login.await()
      if (null == session || !session.matches(storage)) {
        return@withContext DirectoryPhase.FAILED
      }
      load(session)
      DirectoryPhase.READY
    } catch (x: Throwable) {
      if (x is CancellationException) {
        throw x
      }
      if (null != session && x is Exception && KerynexError.requiresRelogin(x) && session.matches(storage)) {
        appEventBus.emitForceLogout(x.message ?: "session_expired", session)
      }
      DirectoryPhase.FAILED
    }
  }
}
