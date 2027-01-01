package io.github.kerynex.android.client

import com.api.v1.*
import org.junit.Assert.*
import org.junit.Test

class TaskApiTest {
  @Test fun decisionsBindTheDisplayedVersion() {
    val snapshot = TaskSnapshot.newBuilder().setOwnerId(3).setConversationId(7).setMessageId(99)
      .setTaskId(5).setVersion(42).setRun(2).setExpiresAt(1234).setState(TaskState.TASK_STATE_PENDING)
      .setProposal(TaskProposal.newBuilder().setTarget("sandbox/actions").setContent("Review")).build()
    assertTrue(runCatching { snapshot.review(4) }.isFailure)
    for (status in RunStatus.entries) {
      val wire = TaskState.valueOf("TASK_STATE_${status.name}")
      assertEquals(status, snapshot.toBuilder().setState(wire).build().review(3).status)
    }
    val task = snapshot.review(3)
    assertEquals(42L, decision(task, true).version)
    assertEquals(2, decision(task, true).run)
    assertFalse(decision(task, true).hasProposal())
    assertEquals(TaskAction.TASK_ACTION_REJECT, decision(task, false).action)
    assertTrue(runCatching { decision(task.copy(status = RunStatus.APPROVED), true) }.isFailure)
  }
}
