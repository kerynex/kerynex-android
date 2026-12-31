package io.github.kerynex.android.client

import com.api.v1.GrantAgentAccessRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyApiTest {
  @Test fun grantIsBoundToOneMessageAndExplicitFileChoice() {
    val chat = 9007199254740993L
    val message = Long.MAX_VALUE
    val wire = grantRequest(chat, message, 27, false).toByteArray()
    val grant = GrantAgentAccessRequest.parseFrom(wire)
    assertEquals(chat, grant.conversationId)
    assertEquals(message, grant.messageId)
    assertEquals(27, grant.agentId)
    assertEquals(3600, grant.ttlSeconds)
    assertFalse(grant.includeAttachment)
    assertTrue(grantRequest(chat, message, 27, true).includeAttachment)
  }
}
