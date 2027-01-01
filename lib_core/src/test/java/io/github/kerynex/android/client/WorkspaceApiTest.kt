package io.github.kerynex.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkspaceApiTest {
  @Test fun preserveScopeOnEditsAndRequireVersionToForget() {
    val scope = Preference(9007199254740993L, 7)
    assertThrows(IllegalArgumentException::class.java) { preferenceChange(scope, "") }
    val saved = scope.copy(version = 44, text = "First preference")
    val request = preferenceChange(saved, "Next preference")
    assertEquals(scope.chat, request.conversationId)
    assertEquals(scope.agent, request.agentId)
    assertEquals(saved.version, request.version)
    assertEquals("Next preference", request.text)
    assertEquals("", preferenceChange(saved, "").text)
    assertThrows(IllegalArgumentException::class.java) { preferenceChange(saved, " ") }
  }
}
