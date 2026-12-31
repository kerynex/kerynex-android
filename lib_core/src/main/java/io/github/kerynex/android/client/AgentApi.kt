package io.github.kerynex.android.client

import com.api.v1.CreateAgentRequest
import com.api.v1.DeleteMyAgentRequest
import com.api.v1.GetAgentInfoRequest
import com.api.v1.GetMiniAppLaunchDataRequest
import com.api.v1.GetMyAgentRequest
import com.api.v1.ListFeaturedAgentsRequest
import com.api.v1.ListMyAgentsRequest
import com.api.v1.RegenerateAgentSecretKeyRequest
import com.api.v1.RegenerateAgentTokenRequest
import com.api.v1.SetAgentConfigRequest
import com.api.v1.SetAgentMiniAppRequest
import com.shared.v1.AgentCommandInfo
import com.shared.v1.AgentCommandList
import com.shared.v1.AgentDeliveryMode
import com.shared.v1.AgentInfo
import com.shared.v1.AgentProfile
import com.shared.v1.AgentVisibility
import io.github.kerynex.android.core.AgentCommandData
import io.github.kerynex.android.core.AgentConfiguration
import io.github.kerynex.android.core.AgentCredentials
import io.github.kerynex.android.core.AgentDelivery
import io.github.kerynex.android.core.AgentInfoData
import io.github.kerynex.android.core.AgentMiniApp
import io.github.kerynex.android.core.CreatedAgent
import io.github.kerynex.android.core.MiniAppLaunchResult
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.OwnedAgent
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AgentApi @Inject constructor(
  private val apiClientFactory: ApiClientFactory,
  private val headers: RpcHeaders
) {
  suspend fun listFeaturedAgents(limit: Int = 50): List<AgentInfoData> {
    return apiClientFactory.createClients()
      .agents
      .listFeaturedAgents(
        request = ListFeaturedAgentsRequest.newBuilder()
          .setLimit(limit)
          .build(),
        headers = headers.current()
      )
      .requireMessage()
      .agentsList
      .map { it.toData() }
  }

  suspend fun getAgentInfo(agentUserId: Int): AgentInfoData? {
    val response = apiClientFactory.createClients()
      .agents
      .getAgentInfo(
        request = GetAgentInfoRequest.newBuilder()
          .setAgentUserId(agentUserId)
          .build(),
        headers = headers.current()
      )
      .requireMessage()

    return if (response.hasAgent()) response.agent.toData() else null
  }

  suspend fun getMiniAppLaunchData(
    agentUserId: Int,
    conversationId: Long,
    startParam: String = ""
  ): MiniAppLaunchResult {
    val response = apiClientFactory.createClients()
      .agents
      .getMiniAppLaunchData(
        request = GetMiniAppLaunchDataRequest.newBuilder()
          .setAgentUserId(agentUserId)
          .setConversationId(conversationId)
          .setStartParam(startParam)
          .setPlatform("android")
          .build(),
        headers = headers.current()
      )
      .requireMessage()

    return MiniAppLaunchResult(response.initData, response.miniAppUrl)
  }

  suspend fun createAgent(username: String, nickname: String, description: String, session: NotificationSession): CreatedAgent {
    val response = apiClientFactory.createClients()
      .agents
      .createAgent(
        request = CreateAgentRequest.newBuilder()
          .setUsername(username)
          .setName(nickname)
          .setSignature(description)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()

    return CreatedAgent(response.profile.toOwned(), AgentCredentials(response.token, response.secretKey))
  }

  suspend fun getMyAgent(id: Int, session: NotificationSession): OwnedAgent {
    val request = GetMyAgentRequest.newBuilder()
      .setAgentUserId(id)
      .build()
    val profile = apiClientFactory.createClients()
      .agents
      .getMyAgent(request, headers.forSession(session))
      .requireMessage()
      .profile
    check(id == profile.user.userId)
    return profile.toOwned()
  }

  suspend fun setAgentConfig(profile: OwnedAgent, config: AgentConfiguration, session: NotificationSession) {
    val request = SetAgentConfigRequest.newBuilder()
      .setAgentUserId(profile.info.userId)
    if (config.isPublic != profile.isPublic) {
      request.setVisibility(if (config.isPublic) AgentVisibility.AGENT_VISIBILITY_PUBLIC else AgentVisibility.AGENT_VISIBILITY_PRIVATE)
    }
    if (profile.allowedIPs != config.allowedIPs) {
      request.addAllIpWhitelist(config.allowedIPs)
    }
    if (profile.info.commands != config.commands) {
      val commands = AgentCommandList.newBuilder()
        .addAllItems(config.commands.map { item ->
          AgentCommandInfo.newBuilder()
            .setCommand(item.command)
            .setDescription(item.description)
            .build()
        })
        .build()
      request.setCommands(commands)
    }
    // The server does not return a saved webhook URL. Omit an unchanged delivery mode.
    if (profile.delivery != config.delivery || null != config.webhookURL) {
      val delivery = when (config.delivery) {
        AgentDelivery.OFF       -> AgentDeliveryMode.AGENT_DELIVERY_MODE_UNSPECIFIED
        AgentDelivery.WEBHOOK   -> AgentDeliveryMode.AGENT_DELIVERY_MODE_WEBHOOK
        AgentDelivery.WEBSOCKET -> AgentDeliveryMode.AGENT_DELIVERY_MODE_WEBSOCKET
      }
      request.setDeliveryMode(delivery)
      config.webhookURL?.let { request.setWebhookUrl(it) }
    }
    apiClientFactory.createClients()
      .agents
      .setAgentConfig(request.build(), headers.forSession(session))
      .requireMessage()
  }

  suspend fun setAgentMiniApp(id: Int, app: AgentMiniApp, session: NotificationSession) {
    val request = SetAgentMiniAppRequest.newBuilder()
      .setAgentUserId(id)
      .setEnabled(app.enabled)
      .setUrl(app.url)
      .addAllAllowedOrigins(app.origins)
      .setPermissions(app.permissions)
      .build()
    apiClientFactory.createClients()
      .agents
      .setAgentMiniApp(request, headers.forSession(session))
      .requireMessage()
  }

  suspend fun regenerateAgentToken(id: Int, session: NotificationSession): AgentCredentials {
    val request = RegenerateAgentTokenRequest.newBuilder()
      .setAgentUserId(id)
      .build()
    val result = apiClientFactory.createClients()
      .agents
      .regenerateAgentToken(request, headers.forSession(session))
      .requireMessage()
    return AgentCredentials(token = result.token)
  }

  suspend fun regenerateAgentSecretKey(id: Int, session: NotificationSession): AgentCredentials {
    val request = RegenerateAgentSecretKeyRequest.newBuilder()
      .setAgentUserId(id)
      .build()
    val result = apiClientFactory.createClients()
      .agents
      .regenerateAgentSecretKey(request, headers.forSession(session))
      .requireMessage()
    return AgentCredentials(secretKey = result.secretKey)
  }

  suspend fun deleteMyAgent(id: Int, session: NotificationSession) {
    val request = DeleteMyAgentRequest.newBuilder()
      .setAgentUserId(id)
      .build()
    apiClientFactory.createClients()
      .agents
      .deleteMyAgent(request, headers.forSession(session))
      .requireMessage()
  }

  suspend fun listMyAgents(): List<AgentInfoData> {
    return apiClientFactory.createClients()
      .agents
      .listMyAgents(ListMyAgentsRequest.getDefaultInstance(), headers.current())
      .requireMessage()
      .agentsList
      .map { it.toData() }
  }
}

private fun AgentInfo.toData(): AgentInfoData {
  return AgentInfoData(
    userId = user.userId,
    username = user.username,
    nickname = user.nickname,
    avatarURL = user.avatarUrl,
    signature = user.signature,
    isSystemAgent = isSystemAgent,
    miniAppEnabled = miniAppEnabled,
    miniAppURL = miniAppUrl,
    miniAppPermissions = miniAppPermissions,
    commands = commandsList.map { it.toData() },
    createdAt = createdAt,
    status = statusValue
  )
}

private fun AgentProfile.toData(): AgentInfoData {
  return AgentInfoData(
    userId = user.userId,
    username = user.username,
    nickname = user.nickname,
    avatarURL = user.avatarUrl,
    signature = user.signature,
    isSystemAgent = isSystemAgent,
    miniAppEnabled = miniAppEnabled,
    miniAppURL = miniAppUrl,
    miniAppPermissions = miniAppPermissions,
    commands = commandsList.map { it.toData() },
    createdAt = createdAt,
    status = statusValue
  )
}

private fun AgentCommandInfo.toData(): AgentCommandData =
  AgentCommandData(command = command, description = description)

private fun AgentProfile.toOwned() = OwnedAgent(
  info = toData(),
  isPublic = AgentVisibility.AGENT_VISIBILITY_PUBLIC == visibility,
  delivery = when (deliveryMode) {
    AgentDeliveryMode.AGENT_DELIVERY_MODE_WEBHOOK   -> AgentDelivery.WEBHOOK
    AgentDeliveryMode.AGENT_DELIVERY_MODE_WEBSOCKET -> AgentDelivery.WEBSOCKET
    else                                           -> AgentDelivery.OFF
  },
  allowedIPs = ipWhitelistList.toList(),
  origins = miniAppAllowedOriginsList.toList(),
  tokenPrefix = tokenPrefix,
  secretPrefix = secretKeyPrefix,
  updatedAt = updatedAt
)
