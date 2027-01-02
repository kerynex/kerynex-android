package io.github.kerynex.android.client

import com.api.v1.*
import com.google.protobuf.MessageLite
import com.google.protobuf.Parser
import io.github.kerynex.android.core.NotificationSession
import javax.inject.Inject

data class SupportReceipt(val id: Long, val reason: String, val status: String, val reply: String)
data class SharedAccess(val id: Long, val agent: Int, val chat: Long, val message: Long, val file: Boolean, val expiry: Long)

class SafetyApi @Inject constructor(
  private val factory: ApiClientFactory,
  private val headers: RpcHeaders,
  private val agents: AgentApi,
  private val messages: MessageApi
) {
  private suspend fun <T : MessageLite> call(
    session: NotificationSession,
    name: String,
    body: MessageLite,
    parser: Parser<T>
  ): T = factory.createClients().safety
    .send("/api.v1.SafetyService/$name", body, headers.forSession(session), parser)
    .requireMessage()

  suspend fun request(session: NotificationSession) = call(session, "RequestAccountDeletion",
    RequestAccountDeletionRequest.getDefaultInstance(), RequestAccountDeletionResponse.parser()).challenge

  suspend fun delete(session: NotificationSession, token: String, code: String) {
    call(session, "DeleteAccount", DeleteAccountRequest.newBuilder()
      .setChallenge(token).setCode(code).setConfirm(true).build(), DeleteAccountResponse.parser())
  }

  suspend fun support(session: NotificationSession, detail: String) = call(session, "ContactSupport",
    ContactSupportRequest.newBuilder().setDetail(detail).build(), ContactSupportResponse.parser()).receipt.caseId

  suspend fun report(session: NotificationSession, chat: Long, id: Long, reason: String) =
    call(session, "ReportMessage", ReportMessageRequest.newBuilder()
      .setConversationId(chat).setMessageId(id).setReason(reason).build(), ReportMessageResponse.parser()).receipt.caseId

  suspend fun cases(session: NotificationSession, before: Long) = call(session, "ListCases",
    ListCasesRequest.newBuilder().setBeforeId(before).build(), ListCasesResponse.parser())
    .casesList.map { SupportReceipt(it.caseId, it.reason, it.status, it.response) }

  suspend fun grants(session: NotificationSession, before: Long) = call(session, "ListAgentGrants",
    ListAgentGrantsRequest.newBuilder().setBeforeId(before).build(), ListAgentGrantsResponse.parser())
    .grantsList.map { SharedAccess(it.grantId, it.agentId, it.conversationId, it.messageId, it.includeAttachment, it.expiresAt) }

  suspend fun agent(id: Int) = checkNotNull(agents.getAgentInfo(id)).also { check(it.userId == id) }

  suspend fun source(session: NotificationSession, chat: Long, id: Long) =
    retryWorkspace { messages.getMessage(chat, id, session) }.also {
      check(it.conversationId == chat.toString() && it.messageId == id && !it.recalled)
    }

  suspend fun grant(session: NotificationSession, chat: Long, id: Long, agent: Int, file: Boolean) {
    call(session, "GrantAgentAccess", grantRequest(chat, id, agent, file), GrantAgentAccessResponse.parser())
  }

  suspend fun revoke(session: NotificationSession, id: Long) {
    call(session, "RevokeAgentAccess", RevokeAgentAccessRequest.newBuilder()
      .setGrantId(id).build(), RevokeAgentAccessResponse.parser())
  }
}

internal fun grantRequest(chat: Long, id: Long, agent: Int, file: Boolean): GrantAgentAccessRequest =
  GrantAgentAccessRequest.newBuilder()
    .setConversationId(chat).setMessageId(id).setAgentId(agent).setTtlSeconds(3600)
    .setIncludeAttachment(file).build()
