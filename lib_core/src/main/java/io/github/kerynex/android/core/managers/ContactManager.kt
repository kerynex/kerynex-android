package io.github.kerynex.android.core.managers

import io.github.kerynex.android.client.ContactApi
import io.github.kerynex.android.core.AccountType
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.PendingFriendRequest
import io.github.kerynex.android.core.PendingRequestData
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.local.LocalDataStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

@Singleton
class ContactManager @Inject constructor(
  private val contactApi: ContactApi,
  private val localDataStore: LocalDataStore,
  private val storage: SecureStorage
) {
  fun observeContacts(): Flow<List<ContactData>> = localDataStore.observeContacts()

  fun observeContactIds(): Flow<Set<Int>> = localDataStore.observeContactIds()

  fun observeRelationship(userId: Int, conversationId: Long) = localDataStore.observeRelationship(userId, conversationId)

  private fun currentSession() = checkNotNull(NotificationSession.current(storage))

  private fun commit(session: NotificationSession, action: () -> Unit) {
    synchronized(storage) {
      check(session.matches(storage))
      action()
    }
  }

  fun observePendingRequests(): Flow<List<PendingRequestData>> =
    localDataStore.observePendingRequests()

  suspend fun getContacts(session: NotificationSession = currentSession()): List<ContactData> {
    check(session.matches(storage))
    val contacts = localDataStore.listContacts()
      .ifEmpty { refreshContacts(session) }
    check(session.matches(storage))
    return contacts
  }

  suspend fun fetchContacts(session: NotificationSession = currentSession()) {
    refreshContacts(session)
  }

  private suspend fun refreshContacts(session: NotificationSession): List<ContactData> {
    val fresh = contactApi.listContacts(session = session)
    commit(session) { localDataStore.upsertContacts(fresh) }
    return fresh
  }

  suspend fun deleteContact(userId: Int, session: NotificationSession = checkNotNull(NotificationSession.current(storage))) {
    contactApi.deleteContact(userId, session)
    commit(session) { localDataStore.deleteContact(userId) }
  }

  suspend fun addContact(targetUserId: Int, session: NotificationSession = currentSession()) {
    contactApi.addContact(targetUserId, session)
    // The server has already created this relationship. Never repeat the mutation if the list refresh fails.
    refreshAfterAdd(session)
  }

  suspend fun updateContactAlias(contactUserId: Int, alias: String?, session: NotificationSession = currentSession()) {
    val value = alias?.trim()
      ?.takeIf { it.isNotEmpty() }
    contactApi.updateContactAlias(contactUserId, value, session)
    commit(session) { localDataStore.updateContactAlias(contactUserId, value) }
  }

  suspend fun searchUsers(
    query: String,
    type: AccountType = AccountType.ACCOUNT_TYPE_UNSPECIFIED,
    session: NotificationSession = currentSession()
  ): List<ContactData> {
    val results = contactApi.searchUsers(query, type, session)
    check(session.matches(storage))
    return results
  }

  suspend fun sendFriendRequest(targetUserId: Int, message: String, session: NotificationSession = currentSession()) {
    contactApi.sendFriendRequest(targetUserId, message, session)
    check(session.matches(storage))
  }

  suspend fun acceptFriendRequest(requestId: Long) {
    val session = currentSession()
    acceptFriendRequest(requestId, session)
    refreshAfterAdd(session)
  }

  private suspend fun refreshAfterAdd(session: NotificationSession) {
    try {
      fetchContacts(session)
    } catch (x: Throwable) {
      if (x is CancellationException || !session.matches(storage)) {
        throw x
      }
    }
  }

  suspend fun acceptFriendRequest(requestId: Long, session: NotificationSession) {
    contactApi.acceptFriendRequest(requestId, session)
    commit(session) { localDataStore.removePendingRequest(requestId) }
  }

  suspend fun rejectFriendRequest(requestId: Long, session: NotificationSession = currentSession()) {
    contactApi.rejectFriendRequest(requestId, session)
    commit(session) { localDataStore.removePendingRequest(requestId) }
  }

  fun observePendingCount(): Flow<Int> = localDataStore.observePendingCount()

  fun observePendingInbox(): Flow<List<PendingFriendRequest>> = localDataStore.observePendingInbox()

  suspend fun refreshPendingRequests(session: NotificationSession) {
    fetchPendingPage(session)
  }

  suspend fun fetchPendingPage(session: NotificationSession, beforeTime: Long? = null, limit: Int = 100): Long? {
    val before = localDataStore.listPendingRequests(beforeTime, limit)
    val fresh = contactApi.listPendingRequests(beforeTime, limit, session)
    val next = fresh.nextBeforeTime(beforeTime)
    commit(session) {
      // Never advance the cursor past a response that raced a newer local decision.
      check(localDataStore.mergePendingRequests(before, fresh.items, limit, beforeTime, fresh.hasMore, fresh.users))
    }
    return next
  }

  suspend fun getPendingRequests(): List<PendingRequestData> =
    listPendingRequests()

  suspend fun listPendingRequests(beforeTime: Long? = null, limit: Int = 20): List<PendingRequestData> {
    val session = currentSession()
    val cached = localDataStore.listPendingRequests(beforeTime, limit)
    if (cached.isNotEmpty()) {
      return cached
    }
    fetchPendingPage(session, beforeTime, limit)
    return synchronized(storage) {
      check(session.matches(storage))
      localDataStore.listPendingRequests(beforeTime, limit)
    }
  }

  suspend fun blockUser(userId: Int, session: NotificationSession = checkNotNull(NotificationSession.current(storage))) {
    contactApi.blockUser(userId, session)
    commit(session) { localDataStore.setBlockedUser(userId, true) }
  }

  suspend fun unblockUser(userId: Int, session: NotificationSession = checkNotNull(NotificationSession.current(storage))) {
    contactApi.unblockUser(userId, session)
    commit(session) { localDataStore.setBlockedUser(userId, false) }
  }

  suspend fun refreshBlockedUsers(session: NotificationSession) {
    val before = localDataStore.listBlockedUsers()
    val current = contactApi.listBlockedUsers(session)
    commit(session) {
      // A sync event arriving during the request is newer than the fetched snapshot.
      if (before == localDataStore.listBlockedUsers() && before.toSet() != current.toSet()) {
        localDataStore.replaceBlockedUsers(current)
      }
    }
  }

  suspend fun getBlockedUsers(): List<Int> {
    val cached = localDataStore.listBlockedUsers()
    if (cached.isNotEmpty()) return cached

    return contactApi.listBlockedUsers()
      .also { localDataStore.replaceBlockedUsers(it) }
  }
}
