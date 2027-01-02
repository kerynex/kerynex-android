package io.github.kerynex.android.client

import com.api.v1.*
import io.github.kerynex.android.core.NotificationSession
import javax.inject.Inject

data class Citation(val chat: Long, val id: Long, val sender: Int, val excerpt: String)
data class SearchBatch(val hits: List<Citation>, val truncated: Boolean, val next: Long = 0)
data class SyncedDraft(val text: String, val anchor: Long, val version: Long, val conflict: Boolean)
data class InboxOptions(val keywords: String, val sharing: Boolean)
data class ContactPresence(val visible: Boolean, val online: Boolean, val seen: Long)
data class Preference(val chat: Long, val agent: Int, val version: Long = 0, val text: String = "")
data class Revision(val run: Int, val version: Long, val content: String, val removed: String, val added: String)
data class DraftHistory(val chat: Long, val source: Long, val agent: Int, val revisions: List<Revision>)

class WorkspaceApi @Inject constructor(private val factory: ApiClientFactory, private val headers: RpcHeaders) {
  suspend fun search(
    session: NotificationSession, query: String, unread: Boolean, files: Boolean,
    sender: Int = 0, chat: Long = 0, root: Long = 0,
    view: String = "", from: Long = 0, until: Long = 0, before: Long = 0
  ): SearchBatch {
    val request = FindSourcesRequest.newBuilder().setQuery(query).setUnreadOnly(unread)
      .setFilesOnly(files).setSenderId(sender).setConversationId(chat).setThreadRootId(root)
      .setView(view).setFromAt(from).setUntilAt(until).setBeforeId(before).build()
    val page = factory.createClients().workspace.send("/api.v1.WorkspaceService/FindSources", request,
      headers.forSession(session), FindSourcesResponse.parser()).requireMessage()
    return SearchBatch(page.hitsList.map { Citation(it.conversationId, it.messageId, it.senderId, it.excerpt) }, page.truncated, page.nextBeforeId)
  }

  suspend fun mark(session: NotificationSession, chat: Long, id: Long, kind: String, enabled: Boolean) {
    val req = SetMessageMarkRequest.newBuilder().setConversationId(chat).setMessageId(id)
      .setKind(kind).setEnabled(enabled).build()
    factory.createClients().workspace.send("/api.v1.WorkspaceService/SetMessageMark", req,
      headers.forSession(session), SetMessageMarkResponse.parser()).requireMessage()
  }

  suspend fun forward(session: NotificationSession, chat: Long, ids: List<Long>, to: Long, merge: Boolean, batch: Long) {
    val req = ForwardMessagesRequest.newBuilder().setConversationId(chat).addAllMessageIds(ids)
      .setDestinationId(to).setMerge(merge).setBatchId(batch).build()
    factory.createClients().workspace.send("/api.v1.WorkspaceService/ForwardMessages", req,
      headers.forSession(session), ForwardMessagesResponse.parser()).requireMessage()
  }

  suspend fun settings(session: NotificationSession, update: InboxOptions? = null): InboxOptions {
    val req = InboxSettingsRequest.newBuilder()
    update?.let { req.setKeywords(it.keywords).setSharePresence(it.sharing) }
    val result = factory.createClients().workspace.send("/api.v1.WorkspaceService/InboxSettings", req.build(),
      headers.forSession(session), InboxSettingsResponse.parser()).requireMessage()
    return InboxOptions(result.keywords, result.sharePresence)
  }

  suspend fun presence(session: NotificationSession, user: Int): ContactPresence {
    val result = factory.createClients().workspace.send("/api.v1.WorkspaceService/GetPresence",
      GetPresenceRequest.newBuilder().setUserId(user).build(), headers.forSession(session),
      GetPresenceResponse.parser()).requireMessage()
    return ContactPresence(result.visible, result.online, result.lastActiveAt)
  }

  suspend fun state(session: NotificationSession, chat: Long, root: Long, edit: SyncedDraft? = null): SyncedDraft {
    val req = ChatStateRequest.newBuilder().setConversationId(chat).setThreadRootId(root)
    edit?.let { req.setDraft(it.text).setAnchorId(it.anchor).setVersion(it.version) }
    val result = factory.createClients().workspace.send("/api.v1.WorkspaceService/ChatState", req.build(),
      headers.forSession(session), ChatStateResponse.parser()).requireMessage()
    return SyncedDraft(result.draft, result.anchorId, result.version, result.conflict)
  }

  suspend fun admin(session: NotificationSession, group: Int, member: Int, enable: Boolean) {
    factory.createClients().groups.setGroupAdmin(SetGroupAdminRequest.newBuilder()
      .setGroupId(group).setUserId(member).setAdmin(enable).build(), headers.forSession(session)).requireMessage()
  }

  suspend fun invite(session: NotificationSession, group: Int, revoke: Boolean): String {
    return factory.createClients().groups.groupInvite(GroupInviteRequest.newBuilder()
      .setGroupId(group).setRevoke(revoke).build(), headers.forSession(session)).requireMessage().token
  }

  suspend fun join(session: NotificationSession, token: String): Int {
    return factory.createClients().groups.joinByInvite(JoinByInviteRequest.newBuilder()
      .setToken(token).build(), headers.forSession(session)).requireMessage().groupId
  }

  suspend fun memories(session: NotificationSession): List<Preference> {
    return factory.createClients().workspace.send("/api.v1.WorkspaceService/ListMemories",
      ListMemoriesRequest.getDefaultInstance(), headers.forSession(session), ListMemoriesResponse.parser())
      .requireMessage().memoriesList.map { Preference(it.conversationId, it.agentId, it.version, it.text) }
  }

  suspend fun save(session: NotificationSession, scope: Preference, value: String) {
    val request = preferenceChange(scope, value)
    check(factory.createClients().workspace.send("/api.v1.WorkspaceService/SetMemory", request,
      headers.forSession(session), SetMemoryResponse.parser()).requireMessage().applied)
  }

  suspend fun drafts(session: NotificationSession, task: Long): DraftHistory {
    val page = factory.createClients().workspace.send("/api.v1.WorkspaceService/ListRevisions",
      ListRevisionsRequest.newBuilder().setTaskId(task).build(), headers.forSession(session),
      ListRevisionsResponse.parser()).requireMessage()
    return DraftHistory(page.conversationId, page.messageId, page.agentId, page.revisionsList.map {
      Revision(it.run, it.version, it.content, it.removed, it.added)
    })
  }
}

internal fun preferenceChange(scope: Preference, value: String): SetMemoryRequest {
  require(scope.chat > 0 && scope.agent > 0 && scope.version >= 0)
  require(value.isNotBlank() || (scope.version > 0 && value.isEmpty()))
  return SetMemoryRequest.newBuilder().setConversationId(scope.chat).setAgentId(scope.agent)
    .setVersion(scope.version).setText(value).build()
}
