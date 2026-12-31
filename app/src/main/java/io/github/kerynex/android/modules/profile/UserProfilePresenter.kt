package io.github.kerynex.android.modules.profile

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.ContactRelationship
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.core.managers.ConversationManager
import io.github.kerynex.android.core.managers.UserManager
import io.github.kerynex.android.widgets.businessErrorResource
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UserProfileState(
  val user: ContactData? = null,
  val failed: Boolean = false,
  val conversationId: Long? = null,
  val isContact: Boolean = false,
  val blocked: Boolean? = null,
  val muted: Boolean? = null,
  val busy: Boolean = false,
  val actionFailed: Boolean = false,
  val actionError: Int? = null
)

internal fun UserProfileState.withRelationship(current: ContactRelationship): UserProfileState = copy(
  user = user?.copy(alias = current.alias),
  isContact = current.isContact,
  blocked = current.blocked,
  muted = if (current.isContact) current.muted ?: muted else null
)

internal fun profileConversationId(owner: Int, peer: Int): Long? {
  if (0 >= owner || 0 >= peer || owner == peer) {
    return null
  }
  val high = maxOf(owner, peer)
    .toLong()
  val low = minOf(owner, peer)
    .toLong()
  return (high shl 32) or low
}

class UserProfilePresenter @Inject constructor(
  private val users: UserManager,
  private val contacts: ContactManager,
  private val conversations: ConversationManager,
  private val storage: SecureStorage
) : Presenter() {
  private val state = MutableStateFlow(UserProfileState())
  val uiState = state.asStateFlow()
  private val login = scope.async(Dispatchers.IO) { NotificationSession.current(storage) }
  private var peer = 0
  private var request: Job? = null
  private var observation: Job? = null
  private var blockedRefresh: Job? = null
  private var relationship: ContactRelationship? = null

  fun load(userId: Int) {
    if (0 >= userId || (0 != peer && peer != userId) || state.value.busy || (request?.isActive ?: false)) {
      return
    }
    peer = userId
    state.value = state.value.copy(failed = false)
    request = scope.launch {
      try {
        val session = checkNotNull(login.await())
        val id = profileConversationId(session.owner, userId)
        val cached = withContext(Dispatchers.IO) {
          val user = users.getCachedPublicProfile(userId)
          check(session.matches(storage))
          user
        }
        state.value = state.value.copy(user = cached ?: state.value.user, conversationId = id)
        if (null != id) {
          observeRelationship(session, id)
          refreshBlocked(session)
        }
        val profile = withContext(Dispatchers.IO) {
          val user = users.refreshPublicProfile(userId)
          check(session.matches(storage))
          user
        }
        val current = relationship
        state.value = state.value.copy(user = if (null == current) profile else profile.copy(alias = current.alias))
      } catch (x: Throwable) {
        ensureActive()
        state.value = state.value.copy(failed = true)
      }
    }
  }

  private fun observeRelationship(session: NotificationSession, id: Long) {
    observation?.cancel()
    observation = scope.launch {
      try {
        contacts.observeRelationship(peer, id)
          .collectLatest { current ->
            if (!withContext(Dispatchers.IO) { session.matches(storage) }) {
              state.value = UserProfileState(failed = true)
              return@collectLatest
            }
            relationship = current
            state.value = state.value.withRelationship(current)
            if (current.isContact && null == state.value.muted) {
              val muted = withContext(Dispatchers.IO) {
                val value = runCatching { conversations.getMutePreference(id, session) }
                  .getOrNull()
                ensureActive()
                check(session.matches(storage))
                value
              }
              state.value = state.value.copy(muted = muted)
            }
          }
      } catch (x: Throwable) {
        ensureActive()
        state.value = state.value.copy(failed = true)
      }
    }
  }

  private fun refreshBlocked(session: NotificationSession) {
    blockedRefresh?.cancel()
    blockedRefresh = scope.launch(Dispatchers.IO) {
      try {
        contacts.refreshBlockedUsers(session)
      } catch (x: Throwable) {
        // Keep the synced local block list available while offline.
        ensureActive()
      }
    }
  }

  fun setBlocked(blocked: Boolean) {
    val current = state.value.blocked ?: return
    if (blocked == current) {
      return
    }
    change { session, _ ->
      if (blocked) {
        contacts.blockUser(peer, session)
      } else {
        contacts.unblockUser(peer, session)
      }
    }
  }

  fun setAlias(alias: String) {
    val value = alias.trim()
      .ifEmpty { null }
    if (!state.value.isContact || value == relationship?.alias) {
      return
    }
    change { session, _ -> contacts.updateContactAlias(peer, value, session) }
  }

  fun deleteContact() {
    if (state.value.isContact) {
      change { session, _ -> contacts.deleteContact(peer, session) }
    }
  }

  fun setMuted(muted: Boolean) {
    val current = state.value.muted ?: return
    if (!state.value.isContact || current == muted) {
      return
    }
    change { session, id ->
      if (muted) {
        conversations.muteConversation(id, session)
      } else {
        conversations.unmuteConversation(id, session)
      }
    }
  }

  private fun change(action: suspend (NotificationSession, Long) -> Unit) {
    val id = state.value.conversationId ?: return
    if (state.value.busy) {
      return
    }
    state.value = state.value.copy(busy = true, actionFailed = false, actionError = null)
    scope.launch {
      try {
        val session = checkNotNull(login.await())
        val confirmed = withContext(Dispatchers.IO) {
          check(session.matches(storage))
          action(session, id)
          // Commit the updated switch and button labels before releasing the input lock, even
          // if the live observer is still processing the previous database snapshot.
          val current = contacts.observeRelationship(peer, id)
            .first()
          check(session.matches(storage))
          current
        }
        relationship = confirmed
        state.value = state.value.withRelationship(confirmed)
          .copy(busy = false)
      } catch (x: Throwable) {
        ensureActive()
        state.value = state.value.copy(busy = false, actionFailed = true, actionError = x.businessErrorResource())
      }
    }
  }

  fun clearActionFailure() {
    state.value = state.value.copy(actionFailed = false, actionError = null)
  }
}
