package io.github.kerynex.android.modules.agents

import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import io.github.kerynex.android.R
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.*
import io.github.kerynex.android.core.managers.AgentManager
import io.github.kerynex.android.widgets.businessErrorResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class AgentOperation {
  LOAD, CREATE, CONFIGURE, MINI_APP, TOKEN, SECRET, DELETE
}

internal data class AdminState(
  val profile: OwnedAgent? = null,
  val working: AgentOperation? = null,
  val failure: Int? = null
)

internal sealed interface AdminResult {
  class Notice(val message: Int) : AdminResult
  data object Deleted : AdminResult
}

class AgentAdminPresenter @AssistedInject constructor(
  private val agents: AgentManager,
  private val storage: SecureStorage,
  @Assisted private val id: Int
) : Presenter() {
  @AssistedFactory
  interface Factory {
    fun create(id: Int): AgentAdminPresenter
  }

  private val session = scope.async(Dispatchers.IO) { NotificationSession.current(storage) }
  // Keep a one-time secret in memory across a stop/start until a visible dialog has accepted it.
  private val pending = MutableStateFlow<AgentCredentials?>(null)
  internal val credentials = pending.filterNotNull()
    .filter {
      withContext(Dispatchers.IO) {
        val login = session.await()
        null != login && login.matches(storage)
      }
    }
  internal val awaitingDisplay get() = null != pending.value

  internal fun displayed(value: AgentCredentials) {
    pending.compareAndSet(value, null)
  }

  private val mutable = MutableStateFlow(AdminState())
  internal val state = mutable.asStateFlow()
  private val results = Channel<AdminResult>(Channel.BUFFERED)
  internal val events = results.receiveAsFlow()

  init {
    if (0 < id) {
      load()
    }
  }

  internal fun load() = perform(AgentOperation.LOAD) { login ->
    val profile = agents.getMyAgent(id, login)
    mutable.value = mutable.value.copy(profile = profile)
  }

  internal fun create(username: String, name: String, signature: String) = perform(AgentOperation.CREATE) { login ->
    val credentials = agents.createAgent(username, name, signature, login)
    pending.value = credentials
  }

  internal fun configure(config: AgentConfiguration) = perform(AgentOperation.CONFIGURE) { login ->
    val existing = checkNotNull(state.value.profile)
    agents.setAgentConfig(existing, config, login)
    val profile = refreshAfterSave(login) ?: return@perform
    // A repeated protobuf field cannot distinguish an omitted list from an empty one.
    val applied = profile.allowedIPs == config.allowedIPs && profile.info.commands == config.commands &&
      profile.isPublic == config.isPublic && AgentInputs.deliveryMatches(config.delivery, profile.delivery)
    results.send(AdminResult.Notice(if (applied) R.string.agent_saved else R.string.agent_config_mismatch))
  }

  internal fun setMiniApp(app: AgentMiniApp) = perform(AgentOperation.MINI_APP) { login ->
    agents.setAgentMiniApp(id, app, login)
    refreshAfterSave(login) ?: return@perform
    results.send(AdminResult.Notice(R.string.agent_saved))
  }

  internal fun regenerate(token: Boolean) = perform(if (token) AgentOperation.TOKEN else AgentOperation.SECRET) { login ->
    val credentials = if (token) {
      agents.regenerateAgentToken(id, login)
    } else {
      agents.regenerateAgentSecretKey(id, login)
    }
    pending.value = credentials
    refreshAfterSave(login)
  }

  internal fun delete() = perform(AgentOperation.DELETE) { login ->
    agents.deleteMyAgent(id, login)
    results.send(AdminResult.Deleted)
  }

  private suspend fun refreshAfterSave(login: NotificationSession): OwnedAgent? {
    return try {
      val profile = agents.getMyAgent(id, login)
      mutable.value = mutable.value.copy(profile = profile)
      profile
    } catch (x: Throwable) {
      // A second, failed read must not prompt a second credential rotation.
      kotlinx.coroutines.currentCoroutineContext()
        .ensureActive()
      if (login.matches(storage)) {
        results.send(AdminResult.Notice(R.string.agent_saved_refresh_failed))
      }
      null
    }
  }

  private fun perform(operation: AgentOperation, action: suspend (NotificationSession) -> Unit) {
    if (null != state.value.working || null != pending.value) {
      return
    }
    mutable.value = state.value.copy(working = operation, failure = null)
    scope.launch(Dispatchers.IO) {
      try {
        val login = session.await()
        if (null != login && login.matches(storage)) {
          action(login)
        }
      } catch (x: Throwable) {
        ensureActive()
        val message = x.businessErrorResource() ?: R.string.request_error
        if (AgentOperation.LOAD == operation) {
          mutable.value = state.value.copy(failure = message)
        } else {
          results.send(AdminResult.Notice(message))
        }
      } finally {
        mutable.value = state.value.copy(working = null)
      }
    }
  }

  override fun close() {
    super.close()
    results.cancel()
    pending.value = null
  }
}
