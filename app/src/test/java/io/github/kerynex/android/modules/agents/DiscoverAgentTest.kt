package io.github.kerynex.android.modules.agents

import org.junit.Assert.assertEquals
import org.junit.Test

class DiscoverAgentTest {
  @Test
  fun catalogAndSearchUseTheSameContactAndOwnershipRules() {
    val agent = DiscoverAgent(42, "Atlas", "", "")
    val search = AgentsUiState(searchResults = listOf(agent), searchQuery = "Atlas")
    assertEquals(AgentAction.NONE, search.actionFor(agent.userId))
    val available = search.copy(ownershipLoaded = true)
    assertEquals(AgentAction.ADD, available.actionFor(agent.userId))
    val busy = available.copy(adding = setOf(agent.userId))
    assertEquals(AgentAction.ADDING, busy.actionFor(agent.userId))
    val added = available.copy(contactIds = setOf(agent.userId))
    assertEquals(AgentAction.NONE, added.actionFor(agent.userId))
    val mine = added.copy(myAgents = listOf(agent))
    assertEquals(AgentAction.MANAGE, mine.actionFor(agent.userId))
  }
}
