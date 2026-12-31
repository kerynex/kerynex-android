package io.github.kerynex.android.modules.search

import io.github.kerynex.android.core.AccountType
import io.github.kerynex.android.core.ContactData
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchContactActionTest {
  private val person = ContactData(42, "alex", "Alex", "", null, accountType = AccountType.ACCOUNT_TYPE_USER)
  private val agent = person.copy(userId = 55, accountType = AccountType.ACCOUNT_TYPE_AGENT)

  @Test
  fun addFriendRestrictsBothTheRequestAndTheVisibleResultsToOrdinaryPeople() {
    val unspecified = person.copy(userId = 61, accountType = AccountType.ACCOUNT_TYPE_UNSPECIFIED)
    val future = person.copy(userId = 62, accountType = AccountType.UNRECOGNIZED)
    val mixed = listOf(agent, person, unspecified, future)
    val users = SearchUiState(activeTab = SearchTab.USERS, usersOnly = true, userResults = mixed)
    assertEquals(AccountType.ACCOUNT_TYPE_USER, users.accountFilter)
    assertEquals(listOf(person), users.visibleUsers)
    assertEquals(SearchAdd.HIDDEN, users.actionFor(agent))
    assertEquals(SearchAdd.REQUEST, users.actionFor(person))

    val global = SearchUiState(activeTab = SearchTab.USERS, userResults = mixed)
    assertEquals(AccountType.ACCOUNT_TYPE_UNSPECIFIED, global.accountFilter)
    assertEquals(mixed, global.visibleUsers)
    assertEquals(SearchAdd.DIRECT, global.actionFor(agent))
  }

  @Test
  fun onlyAgentsCanBeAddedDirectly() {
    val state = SearchUiState()
    assertEquals(SearchAdd.REQUEST, state.actionFor(person))
    assertEquals(SearchAdd.DIRECT, state.actionFor(agent))
    assertEquals(SearchAdd.HIDDEN, state.actionFor(person.copy(accountType = AccountType.ACCOUNT_TYPE_UNSPECIFIED)))
    assertEquals(SearchAdd.HIDDEN, state.actionFor(person.copy(accountType = AccountType.UNRECOGNIZED)))
  }

  @Test
  fun knownContactsAndPendingRequestsCannotTriggerAnotherMutation() {
    val state = SearchUiState(contactIds = setOf(agent.userId), requested = setOf(person.userId))
    assertEquals(SearchAdd.HIDDEN, state.actionFor(agent))
    assertEquals(SearchAdd.SENT, state.actionFor(person))
    val busy = SearchUiState(adding = setOf(person.userId, agent.userId))
    assertEquals(SearchAdd.SENDING, busy.actionFor(person))
    assertEquals(SearchAdd.SENDING, busy.actionFor(agent))
  }
}
