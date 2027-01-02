package io.github.kerynex.android.client

import com.api.v1.*
import io.github.kerynex.android.core.NotificationSession
import javax.inject.Inject

data class Citation(val chat: Long, val id: Long, val sender: Int, val excerpt: String)
data class SearchBatch(val hits: List<Citation>, val truncated: Boolean)
data class Preference(val chat: Long, val agent: Int, val version: Long = 0, val text: String = "")
data class Revision(val run: Int, val version: Long, val content: String, val removed: String, val added: String)
data class DraftHistory(val chat: Long, val source: Long, val agent: Int, val revisions: List<Revision>)

class WorkspaceApi @Inject constructor(private val factory: ApiClientFactory, private val headers: RpcHeaders) {
  suspend fun search(
    session: NotificationSession, query: String, unread: Boolean, files: Boolean,
    sender: Int = 0, chat: Long = 0, root: Long = 0
  ): SearchBatch {
    val request = FindSourcesRequest.newBuilder().setQuery(query).setUnreadOnly(unread)
      .setFilesOnly(files).setSenderId(sender).setConversationId(chat).setThreadRootId(root).build()
    val page = factory.createClients().workspace.send("/api.v1.WorkspaceService/FindSources", request,
      headers.forSession(session), FindSourcesResponse.parser()).requireMessage()
    return SearchBatch(page.hitsList.map { Citation(it.conversationId, it.messageId, it.senderId, it.excerpt) }, page.truncated)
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
