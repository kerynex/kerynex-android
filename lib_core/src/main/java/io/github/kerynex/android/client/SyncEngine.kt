package io.github.kerynex.android.client

import android.util.Log
import com.api.v1.GetCurrentStateRequest
import com.api.v1.Update
import com.shared.v1.ConversationActionType
import com.shared.v1.NonSnUpdate
import com.shared.v1.SnUpdate
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.PendingRequestData
import io.github.kerynex.android.core.requestNative
import io.github.kerynex.android.local.LocalDataStore
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

@Singleton
class SyncEngine @Inject constructor(
  private val apiClientFactory: ApiClientFactory,
  private val headers: RpcHeaders,
  private val activity: ActivityApi,
  private val stateStore: SyncStateStore,
  private val updateDecoder: GatewayUpdateDecoder,
  private val localDataStore: LocalDataStore,
  private val appEventBus: AppEventBus,
  private val notifications: io.github.kerynex.android.util.NotificationHelper,
  private val secureStorage: io.github.kerynex.android.core.SecureStorage
) {
  private val syncMutex = Mutex()

  fun getLocalSn(): Int = stateStore.getLocalSn()

  suspend fun coldStart(): Int = syncMutex.withLock {
    val session = NotificationSession.current(secureStorage) ?: return@withLock 0
    val response = apiClientFactory.createClients()
      .sync
      .getCurrentState(
        request = GetCurrentStateRequest.getDefaultInstance(),
        headers = headers.forSession(session)
      )
      .requireMessage()

    val latestSn = response.state.latestSn
    if (!session.matches(secureStorage)) {
      return@withLock 0
    }
    stateStore.setLocalSn(latestSn, session.id)
    appEventBus.emitConversationsUpdated()
    appEventBus.emitContactsUpdated()
    Log.i("KerynexSync", "Cold-start baseline set to sn=$latestSn")
    latestSn
  }

  suspend fun fetchDifference(): Boolean = syncMutex.withLock {
    val session = NotificationSession.current(secureStorage) ?: return@withLock false
    fetchDifferenceLocked(session)
  }

  private suspend fun fetchDifferenceLocked(session: NotificationSession, pending: Update? = null): Boolean {
    var currentSn = stateStore.getLocalSn()
    var coldStartRequired = false

    while (session.matches(secureStorage)) {
      val config = apiClientFactory.currentConfig()
      val auth = headers.forNotification(session)
        ?.get("Authorization")
        ?.firstOrNull() ?: break
      val request = JSONObject()
        .put("op", "difference")
        .put("sn", currentSn)
        .put("base", config.apiBaseURL)
        .put("device", config.deviceId)
        .put("auth", auth)
      val response = requestNative(request)
      if (!session.matches(secureStorage)) {
        break
      }
      if (response.getBoolean("cold")) {
        appEventBus.emitColdStartRequired()
        coldStartRequired = true
        break
      }
      val updates = response.getJSONArray("updates")
      for (index in 0 until updates.length()) {
        if (!session.matches(secureStorage)) {
          return false
        }
        val bytes = Base64.getDecoder()
          .decode(updates.getString(index))
        val update = SnUpdate.parseFrom(bytes)
        val related = pending?.takeIf { it.snUpdate.sn == update.sn }
        applySnUpdate(update, session, related, allowGap = false)
      }
      currentSn = response.getInt("sn")
      if (!session.matches(secureStorage)) {
        break
      }
      stateStore.setLocalSn(currentSn, session.id)
      if (!response.getBoolean("more")) {
        break
      }
    }

    Log.i("KerynexSync", "Difference sync complete, local_sn=${stateStore.getLocalSn()}")
    return coldStartRequired
  }

  suspend fun processGatewayUpdate(update: Update, isPush: Boolean, session: NotificationSession) {
    when (val classified = updateDecoder.classify(update)) {
      is GatewayUpdate.Sequenced -> syncMutex.withLock {
        if (!session.matches(secureStorage)) {
          return@withLock
        }
        val incoming = classified.payload
        when (applySnUpdate(incoming, session, update, allowGap = true)) {
          SyncSequenceDecision.IGNORE    -> return@withLock
          SyncSequenceDecision.APPLY     -> {
            if (incoming.hasMessageDeleted()) {
              val deletion = incoming.messageDeleted
              appEventBus.removed(session.owner, deletion.conversationId, deletion.messageIdsList)
            } else if (incoming.hasMessageEnvelope() && incoming.messageEnvelope.body.hasRecalled()) {
              val message = incoming.messageEnvelope
              appEventBus.removed(session.owner, message.conversationId, listOf(message.messageId))
            }
          }
          SyncSequenceDecision.FETCH_GAP -> {
            // GetDifference omits the related users and groups. Join them only to the matching SN.
            if (fetchDifferenceLocked(session, update) || stateStore.getLocalSn() < incoming.sn) {
              return@withLock
            }
          }
        }
        notifications.withSession(session) { notifications.onUpdate(incoming, alert = isPush) }
      }
      is GatewayUpdate.Ephemeral -> notifications.withSession(session) {
        applyNonSnUpdate(classified.payload, session.owner, update)
      }
      is GatewayUpdate.Unknown   -> Log.w("KerynexSync", "Received gateway update without payload")
    }
  }

  fun clearLocalData() {
    stateStore.clearCurrentUser()
    localDataStore.clearAll()
  }

  fun resetSyncedData() {
    stateStore.clearCurrentUser()
    localDataStore.clearSyncedData()
  }

  private suspend fun applySnUpdate(
    update: SnUpdate,
    session: NotificationSession,
    raw: Update?,
    allowGap: Boolean
  ): SyncSequenceDecision {
    val decision = applySequencedUpdate(
      currentSn = stateStore.getLocalSn(),
      incomingSn = update.sn,
      allowGap = allowGap,
      apply = {
        notifications.withSession(session) {
          dispatchSnUpdate(update, session.owner, raw)
        }
      },
      commitSn = { stateStore.setLocalSn(it, session.id) }
    )
    if (SyncSequenceDecision.APPLY == decision && session.matches(secureStorage)) {
      if (update.hasMessageEnvelope()) {
        val msg = update.messageEnvelope
        if (msg.senderId > 0 && msg.senderId != session.owner) activity.delivered(session, msg.conversationId, msg.messageId)
      }
      // The flow may suspend. Keep that outside the credential lock.
      when (update.updateCase) {
        SnUpdate.UpdateCase.REMOVED_FROM_GROUP -> appEventBus.emitGroupExit(update.removedFromGroup.groupId)
        SnUpdate.UpdateCase.GROUP_DISSOLVED    -> appEventBus.emitGroupExit(update.groupDissolved.groupId)
        else                                   -> Unit
      }
    }
    return decision
  }

  private fun cachePayload(owner: Int, raw: Update?, message: MessageData? = null) {
    val users = raw?.usersList
      ?.map { it.toRelatedContactData() }
      .orEmpty()
    val groups = raw?.groupsList
      ?.map { it.toData() }
      .orEmpty()
    localDataStore.applyGatewayData(owner, users, groups, message)
  }

  private fun applyNonSnUpdate(update: NonSnUpdate, owner: Int, raw: Update) {
    when (update.updateCase) {
      NonSnUpdate.UpdateCase.MESSAGE_ENVELOPE   -> {
        val message = update.messageEnvelope.toMessageData()
        cachePayload(owner, raw, message)
        if (message.recalled) appEventBus.removed(owner, update.messageEnvelope.conversationId, listOf(message.messageId))
        appEventBus.emitMessagesUpdated(message.conversationId)
        appEventBus.emitConversationsUpdated()
      }
      NonSnUpdate.UpdateCase.CARD_ACTION_ANSWER -> {
        cachePayload(owner, raw)
        val answer = update.cardActionAnswer
        if (answer.text.isNotBlank()) {
          appEventBus.emitCardActionAnswered(
            conversationId = answer.conversationId,
            messageId = answer.messageId,
            agentUserId = answer.agentUserId,
            text = answer.text,
            showAlert = answer.showAlert
          )
        }
      }
      NonSnUpdate.UpdateCase.TYPING -> update.typing.run {
        activity.hint(ActivityHint(owner, conversationId, threadRootId, userId, name, revision, expiresAt))
      }
      NonSnUpdate.UpdateCase.RECEIPTS_CHANGED -> activity.hint(ActivityHint(owner, update.receiptsChanged.conversationId))
      NonSnUpdate.UpdateCase.CARD_ACTION        -> Unit
      NonSnUpdate.UpdateCase.UPDATE_NOT_SET     -> Unit
    }
  }

  private fun dispatchSnUpdate(update: SnUpdate, owner: Int, raw: Update?) {
    notifications.onUpdate(update, alert = false)
    when (update.updateCase) {
      SnUpdate.UpdateCase.MESSAGE_REACTIONS_CHANGED -> localDataStore.applyReactionEvent(update.messageReactionsChanged, secureStorage.getUserId())
      SnUpdate.UpdateCase.MESSAGE_ENVELOPE          -> {
        cachePayload(owner, raw, update.messageEnvelope.toMessageData())
        appEventBus.emitMessagesUpdated(update.messageEnvelope.conversationId.toString())
        appEventBus.emitConversationsUpdated()
      }
      SnUpdate.UpdateCase.CONVERSATION_ACTION       -> {
        localDataStore.applyConversationAction(
          conversationId = update.conversationAction.conversationId,
          action = update.conversationAction.action,
          clearMessages = update.conversationAction.clearMessages
        )
        appEventBus.emitConversationsUpdated()
      }
      SnUpdate.UpdateCase.READ_RECEIPT              -> {
        localDataStore.markConversationRead(
          conversationId = update.readReceipt.conversationId,
          lastReadMessageId = update.readReceipt.lastReadMessageId
        )
        appEventBus.emitConversationsUpdated()
      }
      SnUpdate.UpdateCase.MESSAGE_DELETED           -> {
        if (update.messageDeleted.messageIdsList.isNotEmpty()) {
          localDataStore.deleteMessages(
            conversationId = update.messageDeleted.conversationId,
            messageIds = update.messageDeleted.messageIdsList
          )
        } else {
          localDataStore.deleteHistory(
            conversationId = update.messageDeleted.conversationId,
            upToMessageId = update.messageDeleted.upToMessageId
          )
        }
        appEventBus.emitMessagesUpdated(update.messageDeleted.conversationId.toString())
        appEventBus.emitConversationsUpdated()
      }
      SnUpdate.UpdateCase.FRIEND_REQUEST_RECEIVED   -> {
        val request = update.friendRequestReceived.request
        localDataStore.upsertPendingRequest(
          PendingRequestData(
            requestId = request.requestId,
            fromUserId = request.fromUserId,
            toUserId = request.toUserId,
            message = request.message.takeIf { it.isNotBlank() },
            status = 1,
            createdAt = request.createdAt
          )
        )
        appEventBus.emitContactsUpdated()
      }
      SnUpdate.UpdateCase.FRIEND_REQUEST_ACCEPTED   -> {
        localDataStore.removePendingRequest(update.friendRequestAccepted.request.requestId)
        localDataStore.clearContacts()
        appEventBus.emitContactsUpdated()
      }
      SnUpdate.UpdateCase.FRIEND_REQUEST_REJECTED   -> {
        localDataStore.removePendingRequest(update.friendRequestRejected.requestId)
        appEventBus.emitContactsUpdated()
      }
      SnUpdate.UpdateCase.CONTACT_DELETED           -> {
        localDataStore.deleteContact(update.contactDeleted.peerUserId)
        appEventBus.emitContactsUpdated()
      }
      SnUpdate.UpdateCase.USER_BLOCK_TOGGLED        -> {
        localDataStore.setBlockedUser(
          userId = update.userBlockToggled.targetUserId,
          isBlocked = update.userBlockToggled.isBlocked
        )
        appEventBus.emitContactsUpdated()
      }
      SnUpdate.UpdateCase.CONTACT_ALIAS_UPDATED     -> {
        localDataStore.updateContactAlias(
          userId = update.contactAliasUpdated.contactUserId,
          alias = update.contactAliasUpdated.newAlias.takeIf { it.isNotBlank() }
        )
        appEventBus.emitContactsUpdated()
      }
      SnUpdate.UpdateCase.USER_PROFILE_UPDATED,
      SnUpdate.UpdateCase.USERNAME_CHANGED          -> {
        val userId = if (update.hasUserProfileUpdated()) {
          update.userProfileUpdated.userId
        } else {
          update.usernameChanged.userId
        }
        // A full profile can replace the public fields without evicting private aliases.
        if (null != raw && raw.usersList.any { userId == it.userId }) {
          cachePayload(owner, raw)
          appEventBus.emitContactsUpdated()
          return
        }
        localDataStore.deleteUserCache(userId)
        localDataStore.clearContacts()
        appEventBus.emitContactsUpdated()
      }
      SnUpdate.UpdateCase.FRIEND_REQUEST_SENT       -> {
        localDataStore.clearContacts()
        appEventBus.emitContactsUpdated()
      }
      SnUpdate.UpdateCase.CONTACT_ADDED             -> {
        localDataStore.clearContacts()
        appEventBus.emitContactsUpdated()
      }
      SnUpdate.UpdateCase.AGENT_STATUS_CHANGED      -> {
        localDataStore.updateAgentStatus(
          agentUserId = update.agentStatusChanged.agentUserId,
          status = update.agentStatusChanged.newStatus.number
        )
        localDataStore.clearContacts()
        appEventBus.emitAgentsUpdated()
        appEventBus.emitContactsUpdated()
      }
      SnUpdate.UpdateCase.REMOVED_FROM_GROUP,
      SnUpdate.UpdateCase.GROUP_DISSOLVED           -> {
        val groupId = if (update.hasRemovedFromGroup()) {
          update.removedFromGroup.groupId
        } else {
          update.groupDissolved.groupId
        }
        localDataStore.deleteGroup(groupId)
        localDataStore.applyConversationAction(
          conversationId = groupId.toLong(),
          action = ConversationActionType.CONVERSATION_ACTION_TYPE_DELETE,
          clearMessages = true
        )
        appEventBus.emitConversationsUpdated()
      }
      SnUpdate.UpdateCase.UPDATE_NOT_SET            -> Unit
    }
    // Apply public profile replacements after invalidation. A removal must never add a group back.
    if (null != raw && !update.hasMessageEnvelope() && !update.hasRemovedFromGroup() && !update.hasGroupDissolved()) {
      cachePayload(owner, raw)
    }
  }
}
