package io.github.kerynex.android.modules.search

import io.github.kerynex.android.core.AccountType
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.managers.RecentChat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchContactActionTest {
  private val person = ContactData(42, "alex", "Alex", "", null, accountType = AccountType.ACCOUNT_TYPE_USER)
  private val agent = person.copy(userId = 55, accountType = AccountType.ACCOUNT_TYPE_AGENT)

  @Test
  fun addFriendShowsOnlyOrdinaryPeopleAndNeverShowsRecentChats() {
    val unspecified = person.copy(userId = 61, accountType = AccountType.ACCOUNT_TYPE_UNSPECIFIED)
    val future = person.copy(userId = 62, accountType = AccountType.UNRECOGNIZED)
    val mixed = listOf(agent, person, unspecified, future)
    val users = SearchUiState(usersOnly = true, userResults = mixed, query = "alex")
    assertEquals(listOf(person), users.visibleUsers)
    assertEquals(SearchAdd.HIDDEN, users.actionFor(agent))
    assertEquals(SearchAdd.HIDDEN, users.actionFor(unspecified))
    assertEquals(SearchAdd.HIDDEN, users.actionFor(future))
    assertEquals(SearchAdd.REQUEST, users.actionFor(person))
    assertFalse(users.copy(query = "").showRecent)
  }

  @Test
  fun messageSearchHidesHistoryWhileTypingAndNeverOffersUserActions() {
    val recent = RecentChat("42", null, person)
    val state = SearchUiState(recent = listOf(recent), userResults = listOf(person, agent))
    assertTrue(state.showRecent)
    assertTrue(state.copy(query = "  ").showRecent)
    val searching = state.copy(query = "alex")
    assertFalse(searching.showRecent)
    assertTrue(searching.visibleUsers.isEmpty())
    assertEquals(SearchAdd.HIDDEN, searching.actionFor(person))
    assertEquals(SearchAdd.HIDDEN, searching.actionFor(agent))
  }

  @Test
  fun knownContactsAndPendingRequestsCannotTriggerAnotherMutation() {
    val state = SearchUiState(usersOnly = true)
    assertEquals(SearchAdd.HIDDEN, state.copy(contactIds = setOf(person.userId))
      .actionFor(person))
    assertEquals(SearchAdd.SENT, state.copy(requested = setOf(person.userId))
      .actionFor(person))
    assertEquals(SearchAdd.SENDING, state.copy(adding = setOf(person.userId))
      .actionFor(person))
  }
}
