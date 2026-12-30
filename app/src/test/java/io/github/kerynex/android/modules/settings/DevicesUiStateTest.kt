package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.core.DeviceData
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DevicesUiStateTest {
  private val remote = DeviceData("id", 0, "", "", "", "", "session", 0L, 0L, false)
  private val loaded = DevicesUiState(listOf(remote))

  @Test
  fun showFullPageProgressOnlyWhileWaitingForFirstRows() {
    assertTrue(DevicesUiState(isLoading = true).showProgress)
    assertFalse(DevicesUiState().showProgress)
    assertFalse(DevicesUiState(failed = true).showProgress)
    val removing = loaded.copy(isLoading = true, removingSession = remote.sessionId)
    assertFalse(removing.showProgress)
    assertFalse(removing.canRemove(remote))
    assertFalse(loaded.copy(failed = true)
      .canRemove(remote))
  }

  @Test
  fun removalRequiresAnUnambiguousCurrentMatchForTheRemoteSession() {
    assertTrue(loaded.canRemove(remote))
    val replacement = remote.copy(sessionId = "replacement")
    assertFalse(loaded.canRemove(replacement))
    assertFalse(DevicesUiState(listOf(remote, replacement))
      .canRemove(remote))
    val local = remote.copy(isCurrent = true)
    assertFalse(DevicesUiState(listOf(local))
      .canRemove(local))
    val unknown = remote.copy(sessionId = "")
    assertFalse(DevicesUiState(listOf(unknown))
      .canRemove(unknown))
  }
}
