package io.github.kerynex.android.core.managers

import io.github.kerynex.android.client.AgentApi
import io.github.kerynex.android.core.*
import io.github.kerynex.android.local.LocalDataStore
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AgentManager @Inject constructor(
  private val agentApi: AgentApi,
  private val localDataStore: LocalDataStore,
  private val storage: SecureStorage,
  private val events: AppEventBus
) {
  fun getCachedAgentInfo(agentUserId: Int): AgentInfoData? = localDataStore.getAgent(agentUserId)

  suspend fun fetchAgentInfo(agentUserId: Int): AgentInfoData? =
    agentApi.getAgentInfo(agentUserId)
      ?.also { localDataStore.upsertAgent(it) }

  suspend fun listFeaturedAgents(limit: Int = 50): List<AgentInfoData> {
    val cached = localDataStore.listFeaturedAgents(limit)
    if (cached.isNotEmpty()) {
      return cached
    }

    return agentApi.listFeaturedAgents(limit)
      .also { localDataStore.upsertAgents(it, featured = true) }
  }

  suspend fun getAgentInfo(agentUserId: Int): AgentInfoData? {
    return localDataStore.getAgent(agentUserId)
      ?: agentApi.getAgentInfo(agentUserId)
        ?.also { localDataStore.upsertAgent(it) }
  }

  suspend fun getMiniAppLaunchData(
    agentUserId: Int,
    conversationId: Long,
    startParam: String = ""
  ): MiniAppLaunchResult {
    // The current server treats zero as group 0. Discover and direct links have a private context.
    val chat = if (0L == conversationId) {
      val owner = storage.getUserId()
      require(0 < owner && 0 < agentUserId)
      val high = maxOf(owner, agentUserId)
        .toLong()
      val low = minOf(owner, agentUserId)
        .toLong()
      (high shl 32) or low
    } else {
      conversationId
    }
    return agentApi.getMiniAppLaunchData(agentUserId, chat, startParam)
  }

  private fun publish(profile: OwnedAgent, session: NotificationSession) {
    synchronized(storage) {
      check(session.matches(storage))
      localDataStore.upsertAgent(profile.info, featured = if (profile.isPublic) null else false, mine = true)
    }
    events.emitAgentsUpdated()
  }

  suspend fun createAgent(username: String, name: String, signature: String, session: NotificationSession): AgentCredentials {
    val result = agentApi.createAgent(username, name, signature, session)
    check(session.matches(storage))
    // A cache failure must never discard the only copy of the new credentials.
    try {
      publish(result.profile, session)
    } catch (x: Throwable) {
      if (x is kotlinx.coroutines.CancellationException || !session.matches(storage)) {
        throw x
      }
      events.emitAgentsUpdated()
    }
    events.emitContactsUpdated()
    return result.credentials
  }

  suspend fun getMyAgent(id: Int, session: NotificationSession): OwnedAgent =
    agentApi.getMyAgent(id, session)
      .also { publish(it, session) }

  suspend fun setAgentConfig(profile: OwnedAgent, config: AgentConfiguration, session: NotificationSession) {
    agentApi.setAgentConfig(profile, config, session)
  }

  suspend fun setAgentMiniApp(id: Int, app: AgentMiniApp, session: NotificationSession) {
    agentApi.setAgentMiniApp(id, app, session)
  }

  suspend fun regenerateAgentToken(id: Int, session: NotificationSession) =
    agentApi.regenerateAgentToken(id, session)

  suspend fun regenerateAgentSecretKey(id: Int, session: NotificationSession) =
    agentApi.regenerateAgentSecretKey(id, session)

  suspend fun deleteMyAgent(id: Int, session: NotificationSession) {
    agentApi.deleteMyAgent(id, session)
    synchronized(storage) {
      check(session.matches(storage))
      localDataStore.deleteAgent(id)
    }
    events.emitAgentsUpdated()
    events.emitContactsUpdated()
  }

  suspend fun listMyAgents(): List<AgentInfoData> {
    val cached = localDataStore.listMyAgents()
    if (cached.isNotEmpty()) {
      return cached
    }

    return agentApi.listMyAgents()
      .also { localDataStore.upsertAgents(it, mine = true) }
  }
}
