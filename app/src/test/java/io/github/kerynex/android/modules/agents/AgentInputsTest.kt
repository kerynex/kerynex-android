package io.github.kerynex.android.modules.agents

import io.github.kerynex.android.core.AgentCommandData
import io.github.kerynex.android.core.AgentDelivery
import org.junit.Assert.*
import org.junit.Test

class AgentInputsTest {
  @Test
  fun commandsNormalizeTheSlashAndKeepDescriptions() {
    val commands = AgentInputs.commands("/help Show all commands\n\nstart Start here")
    assertEquals(listOf(AgentCommandData("/help", "Show all commands"), AgentCommandData("start", "Start here")), commands)
    assertNull(AgentInputs.commands("help First\n/help Duplicate"))
    assertNull(AgentInputs.commands("help"))
    assertNull(AgentInputs.commands("//bad Command"))
    assertEquals(emptyList<AgentCommandData>(), AgentInputs.commands(""))
    assertEquals(1, AgentInputs.length("🤖"))
  }

  @Test
  fun ipAddressesAreNumericAndThePrefixMatchesTheAddressFamily() {
    assertTrue(AgentInputs.validIP("192.0.2.10"))
    assertTrue(AgentInputs.validIP("192.0.2.0/24"))
    assertTrue(AgentInputs.validIP("2001:db8::/64"))
    assertFalse(AgentInputs.validIP("example.com"))
    assertFalse(AgentInputs.validIP("192.0.2.256"))
    assertFalse(AgentInputs.validIP("192.0.2.0/33"))
    assertFalse(AgentInputs.validIP("2001:db8::/129"))
  }

  @Test
  fun originsAreStricterThanAppAddressesAndUnknownPermissionBitsSurvive() {
    assertTrue(AgentInputs.https("https://example.com:8080", originOnly = true))
    assertTrue(AgentInputs.https("https://example.com/start?q=1"))
    assertFalse(AgentInputs.https("https://example.com/start?q=1", originOnly = true))
    assertFalse(AgentInputs.https("http://example.com"))
    assertFalse(AgentInputs.https("https://user@example.com"))
    assertEquals(9, AgentInputs.permissions(10, clipboard = true, scan = false))
    assertTrue(AgentInputs.deliveryMatches(AgentDelivery.OFF, AgentDelivery.WEBHOOK))
    assertFalse(AgentInputs.deliveryMatches(AgentDelivery.OFF, AgentDelivery.WEBSOCKET))
  }
}
