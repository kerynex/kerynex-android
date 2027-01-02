package io.github.kerynex.android.client

import com.api.v1.AcceptFriendRequestRequest
import com.api.v1.AddContactRequest
import com.api.v1.BlockUserRequest
import com.api.v1.DeleteContactRequest
import com.api.v1.ListBlockedRequest
import com.api.v1.ListContactsRequest
import com.api.v1.ListPendingRequestsRequest
import com.api.v1.RejectFriendRequestRequest
import com.api.v1.SearchAccountType
import com.api.v1.SearchUsersRequest
import com.api.v1.SendFriendRequestRequest
import com.api.v1.UnblockUserRequest
import com.api.v1.UpdateContactAliasRequest
import com.shared.v1.ContactItem
import com.shared.v1.PendingRequestItem
import io.github.kerynex.android.core.AccountType
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.PendingRequestData
import io.github.kerynex.android.core.PendingRequestBatch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContactApi @Inject constructor(
  private val apiClientFactory: ApiClientFactory,
  private val headers: RpcHeaders
) {
  suspend fun listContacts(limit: Int = 200, session: NotificationSession? = null): List<ContactData> {
    val contacts = mutableListOf<ContactData>()
    var afterId: Int? = null

    do {
      val request = ListContactsRequest.newBuilder()
        .setLimit(limit)
        .apply {
          afterId?.let { this.setAfterId(it) }
        }
        .build()
      val response = apiClientFactory.createClients()
        .contacts
        .listContacts(request, headers.forSession(session))
        .requireMessage()

      val page = response.contactsList.map { it.toData() }
      contacts += page
      afterId = page.lastOrNull()?.userId
    } while (response.hasMore && afterId != null)

    return contacts
  }

  suspend fun addContact(targetUserId: Int, session: NotificationSession? = null) {
    apiClientFactory.createClients()
      .contacts
      .addContact(
        request = AddContactRequest.newBuilder()
          .setTargetUserId(targetUserId)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun deleteContact(userId: Int, session: NotificationSession? = null) {
    apiClientFactory.createClients()
      .contacts
      .deleteContact(
        request = DeleteContactRequest.newBuilder()
          .setContactUserId(userId)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun updateContactAlias(contactUserId: Int, alias: String?, session: NotificationSession? = null) {
    apiClientFactory.createClients()
      .contacts
      .updateContactAlias(
        request = UpdateContactAliasRequest.newBuilder()
          .setContactUserId(contactUserId)
          .apply {
            if (!alias.isNullOrBlank()) {
              this.setAlias(alias)
            }
          }
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun searchUsers(
    query: String,
    type: AccountType = AccountType.ACCOUNT_TYPE_UNSPECIFIED,
    session: NotificationSession? = null
  ): List<ContactData> {
    if (query.isBlank()) {
      return emptyList()
    }
    val filter = when (type) {
      AccountType.ACCOUNT_TYPE_AGENT       -> SearchAccountType.SEARCH_ACCOUNT_TYPE_AGENT
      AccountType.ACCOUNT_TYPE_USER        -> SearchAccountType.SEARCH_ACCOUNT_TYPE_USER
      AccountType.ACCOUNT_TYPE_UNSPECIFIED -> SearchAccountType.SEARCH_ACCOUNT_TYPE_UNSPECIFIED
      AccountType.UNRECOGNIZED             -> return emptyList()
    }
    return apiClientFactory.createClients()
      .contacts
      .searchUsers(
        request = SearchUsersRequest.newBuilder()
          .setQuery(query.trim())
          .setAccountType(filter)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
      .itemsList
      .map { it.toRelatedContactData() }
  }

  suspend fun sendFriendRequest(targetUserId: Int, message: String, session: NotificationSession? = null) {
    apiClientFactory.createClients()
      .contacts
      .sendFriendRequest(
        request = SendFriendRequestRequest.newBuilder()
          .setTargetUserId(targetUserId)
          .setMessage(message)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun acceptFriendRequest(requestId: Long, session: NotificationSession? = null) {
    apiClientFactory.createClients()
      .contacts
      .acceptFriendRequest(
        request = AcceptFriendRequestRequest.newBuilder()
          .setRequestId(requestId)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun rejectFriendRequest(requestId: Long, session: NotificationSession? = null) {
    apiClientFactory.createClients()
      .contacts
      .rejectFriendRequest(
        request = RejectFriendRequestRequest.newBuilder()
          .setRequestId(requestId)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  internal suspend fun listPendingRequests(beforeTime: Long?, limit: Int, session: NotificationSession): PendingRequestBatch {
    val response = apiClientFactory.createClients()
      .contacts
      .listPendingRequests(
        request = ListPendingRequestsRequest.newBuilder()
          .setLimit(limit)
          .apply {
            beforeTime?.let { this.setBeforeTime(it) }
          }
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
    return PendingRequestBatch(
      items = response.itemsList.map { it.toData() },
      users = response.usersList.map { it.toRelatedContactData() },
      hasMore = response.hasMore
    )
  }

  suspend fun blockUser(userId: Int, session: NotificationSession? = null) {
    apiClientFactory.createClients()
      .contacts
      .blockUser(
        request = BlockUserRequest.newBuilder()
          .setTargetUserId(userId)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun unblockUser(userId: Int, session: NotificationSession? = null) {
    apiClientFactory.createClients()
      .contacts
      .unblockUser(
        request = UnblockUserRequest.newBuilder()
          .setTargetUserId(userId)
          .build(),
        headers = headers.forSession(session)
      )
      .requireMessage()
  }

  suspend fun listBlockedUsers(session: NotificationSession? = null): List<Int> {
    return apiClientFactory.createClients()
      .contacts
      .listBlocked(ListBlockedRequest.getDefaultInstance(), headers.forSession(session))
      .requireMessage()
      .blockedList
      .map { it.user.userId }
  }
}

private fun ContactItem.toData(): ContactData =
  user.toRelatedContactData(alias = if (hasAlias()) alias else null)

private fun PendingRequestItem.toData(): PendingRequestData =
  PendingRequestData(
    requestId = requestId,
    fromUserId = fromUserId,
    toUserId = toUserId,
    message = message.takeIf { it.isNotBlank() },
    status = 1,
    createdAt = createdAt
  )
