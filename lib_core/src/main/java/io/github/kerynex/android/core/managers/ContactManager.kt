package io.github.kerynex.android.core.managers

import io.github.kerynex.android.client.ContactApi
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.PendingRequestData
import io.github.kerynex.android.local.LocalDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContactManager @Inject constructor(
  private val contactApi: ContactApi,
  private val localDataStore: LocalDataStore,
  private val storage: SecureStorage
) {
  fun observeContacts(): Flow<List<ContactData>> = localDataStore.observeContacts()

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

  suspend fun getContacts(): List<ContactData> {
    val session = currentSession()
    val cached = localDataStore.listContacts()
    return cached.ifEmpty { refreshContacts(session) }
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

  suspend fun addContact(targetUserId: Int) {
    contactApi.addContact(targetUserId)
    fetchContacts()
  }

  suspend fun updateContactAlias(contactUserId: Int, alias: String?) {
    contactApi.updateContactAlias(contactUserId, alias)
    localDataStore.updateContactAlias(contactUserId, alias)
  }

  suspend fun searchUsers(query: String): List<ContactData> = contactApi.searchUsers(query)

  suspend fun sendFriendRequest(targetUserId: Int, message: String) {
    contactApi.sendFriendRequest(targetUserId, message)
  }

  suspend fun acceptFriendRequest(requestId: Long) {
    val session = currentSession()
    acceptFriendRequest(requestId, session)
    // Repository callers also expect updated contacts. A failed refresh cannot undo the decision.
    try {
      fetchContacts(session)
    } catch (x: Throwable) {
      if (x is CancellationException) {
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

  suspend fun refreshPendingRequests(session: NotificationSession) {
    // A single page covers the inbox badge up to its overflow threshold.
    val limit = 100
    val before = localDataStore.listPendingRequests(limit = limit)
    val fresh = contactApi.listPendingRequests(limit = limit, session = session)
    if (before != fresh) {
      commit(session) { localDataStore.mergePendingRequests(before, fresh, limit) }
    }
  }

  suspend fun getPendingRequests(): List<PendingRequestData> =
    listPendingRequests()

  suspend fun listPendingRequests(beforeTime: Long? = null, limit: Int = 20): List<PendingRequestData> {
    val session = currentSession()
    val cached = localDataStore.listPendingRequests(beforeTime, limit)
    if (cached.isNotEmpty()) {
      return cached
    }
    val fresh = contactApi.listPendingRequests(beforeTime, limit, session)
    commit(session) { localDataStore.upsertPendingRequests(fresh) }
    return fresh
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
