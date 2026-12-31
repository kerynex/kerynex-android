package io.github.kerynex.android.core

val AgentInfoData.isDeleted: Boolean get() = 2 == status

enum class AgentDelivery {
  OFF, WEBHOOK, WEBSOCKET
}

data class OwnedAgent(
  val info: AgentInfoData,
  val isPublic: Boolean,
  val delivery: AgentDelivery,
  val allowedIPs: List<String>,
  val origins: List<String>,
  val tokenPrefix: String,
  val secretPrefix: String,
  val updatedAt: Long
)

data class AgentConfiguration(
  val isPublic: Boolean,
  val allowedIPs: List<String>,
  val commands: List<AgentCommandData>,
  val delivery: AgentDelivery,
  val webhookURL: String?
)

data class AgentMiniApp(
  val enabled: Boolean,
  val url: String,
  val origins: List<String>,
  val permissions: Int
)

// These values only exist between a successful operation and the one-time dialog.
class AgentCredentials(val token: String? = null, val secretKey: String? = null)
class CreatedAgent(val profile: OwnedAgent, val credentials: AgentCredentials)
