package io.github.kerynex.android.client

import com.api.v1.*
import io.github.kerynex.android.core.NotificationSession
import javax.inject.Inject

enum class RunStatus { UNSPECIFIED, QUEUED, RUNNING, PENDING, APPROVED, SUCCEEDED, REJECTED, CANCELLED, EXPIRED, FAILED, REVOKED }

data class ActionReview(
  val id: Long, val run: Int, val version: Long, val chat: Long, val message: Long,
  val agent: Int, val status: RunStatus, val content: String, val target: String,
  val expires: Long, val result: String, val failure: String
)

internal fun TaskSnapshot.review(owner: Int): ActionReview {
  check(ownerId == owner && taskId > 0 && version > 0 && run > 0 && conversationId > 0 && messageId > 0)
  // Release builds may rename enum constants. Match the generated values directly.
  val status = when (state) {
    TaskState.TASK_STATE_QUEUED -> RunStatus.QUEUED
    TaskState.TASK_STATE_RUNNING -> RunStatus.RUNNING
    TaskState.TASK_STATE_PENDING -> RunStatus.PENDING
    TaskState.TASK_STATE_APPROVED -> RunStatus.APPROVED
    TaskState.TASK_STATE_SUCCEEDED -> RunStatus.SUCCEEDED
    TaskState.TASK_STATE_REJECTED -> RunStatus.REJECTED
    TaskState.TASK_STATE_CANCELLED -> RunStatus.CANCELLED
    TaskState.TASK_STATE_EXPIRED -> RunStatus.EXPIRED
    TaskState.TASK_STATE_FAILED -> RunStatus.FAILED
    TaskState.TASK_STATE_REVOKED -> RunStatus.REVOKED
    else -> RunStatus.UNSPECIFIED
  }
  if (status == RunStatus.PENDING) {
    check(proposal.target == "sandbox/actions" && proposal.content.isNotBlank() && expiresAt > 0)
  }
  return ActionReview(taskId, run, version, conversationId, messageId, agentId, status,
    proposal.content, proposal.target, expiresAt, resultId, failure)
}

class TaskApi @Inject constructor(private val factory: ApiClientFactory, private val headers: RpcHeaders) {
  suspend fun list(session: NotificationSession, chat: Long = 0, message: Long = 0): List<ActionReview> {
    val items = mutableListOf<ActionReview>()
    var before = 0L
    do {
      val request = ListTasksRequest.newBuilder().setActiveOnly(chat == 0L)
        .setConversationId(chat).setBeforeId(before).build()
      val page = factory.createClients().tasks.send("/api.v1.TaskService/ListTasks", request,
        headers.forSession(session), ListTasksResponse.parser()).requireMessage()
      page.tasksList.filter { message == 0L || (it.messageId == message && it.conversationId == chat) }
        .mapTo(items) { it.review(session.owner) }
      check(page.nextBeforeId >= 0L && (before == 0L || page.nextBeforeId < before))
      before = page.nextBeforeId
    } while (before > 0)
    return items
  }

  suspend fun load(session: NotificationSession, id: Long): ActionReview {
    val request = GetTaskRequest.newBuilder().setTaskId(id).build()
    return factory.createClients().tasks.send("/api.v1.TaskService/GetTask", request,
      headers.forSession(session), GetTaskResponse.parser()).requireMessage().task
      .review(session.owner).also { check(it.id == id) }
  }

  suspend fun decide(session: NotificationSession, task: ActionReview, approve: Boolean): ActionReview {
    val request = decision(task, approve)
    return factory.createClients().tasks.send("/api.v1.TaskService/UpdateTask", request,
      headers.forSession(session), UpdateTaskResponse.parser()).requireMessage().task
      .review(session.owner).also { check(it.id == task.id) }
  }
}

internal fun decision(task: ActionReview, approve: Boolean): UpdateTaskRequest {
  check(task.status == RunStatus.PENDING)
  return UpdateTaskRequest.newBuilder().setTaskId(task.id).setRun(task.run).setVersion(task.version)
    .setAction(if (approve) TaskAction.TASK_ACTION_APPROVE else TaskAction.TASK_ACTION_REJECT).build()
}
