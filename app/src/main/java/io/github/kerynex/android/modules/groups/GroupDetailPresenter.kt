package io.github.kerynex.android.modules.groups

import io.github.kerynex.android.core.MediaPurpose
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.managers.ConversationManager
import io.github.kerynex.android.widgets.businessErrorResource
import io.github.kerynex.android.R
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.GroupData
import io.github.kerynex.android.core.GroupMemberData
import io.github.kerynex.android.core.MediaFileData
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.core.managers.GroupManager
import io.github.kerynex.android.core.managers.MediaManager
import io.github.kerynex.android.core.managers.UserManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GroupDetailUiState(
  val group: GroupData? = null,
  val members: List<GroupMemberData> = emptyList(),
  val memberProfiles: Map<Int, ContactData> = emptyMap(),
  val contacts: List<ContactData> = emptyList(),
  val currentUserId: Int = 0,
  val isLoading: Boolean = false,
  val isInviting: Boolean = false,
  val isSavingName: Boolean = false,
  val isSavingDescription: Boolean = false,
  val isSavingAvatar: Boolean = false,
  val isExiting: Boolean = false,
  val removingMemberIds: Set<Int> = emptySet(),
  val error: String? = null,
  val muted: Boolean? = null,
  val updatingMute: Boolean = false,
  val leftGroup: Boolean = false
)

class GroupDetailPresenter @dagger.assisted.AssistedInject constructor(
  private val groupManager: GroupManager,
  private val conversations: ConversationManager,
  private val contactManager: ContactManager,
  private val mediaManager: MediaManager,
  private val userManager: UserManager,
  private val secureStorage: SecureStorage,
  appEventBus: AppEventBus,
  @dagger.assisted.Assisted private val groupId: Int
) : Presenter() {
  @dagger.assisted.AssistedFactory
  interface Factory {
    fun create(groupId: Int): GroupDetailPresenter
  }

  private val session = scope.async(Dispatchers.IO) { NotificationSession.current(secureStorage) }
  private val notices = Channel<Int>(Channel.CONFLATED)
  internal val muteNotices = notices.receiveAsFlow()

  val groupExited = appEventBus.watchGroupExit(scope, groupId.toLong())
  private val _uiState = MutableStateFlow(
    GroupDetailUiState(currentUserId = secureStorage.getUserId())
  )
  val uiState: StateFlow<GroupDetailUiState> = _uiState.asStateFlow()

  init {
    loadGroupDetail()
  }

  internal fun updateMute(requested: Boolean?) {
    val state = _uiState.value
    if (state.leftGroup || state.updatingMute) {
      return
    }
    _uiState.update { it.copy(updatingMute = true) }
    scope.launch(Dispatchers.IO) {
      val login = session.await() ?: return@launch
      try {
        if (!login.matches(secureStorage)) {
          return@launch
        }
        val id = groupId.toLong()
        val muted = if (null == requested) {
          conversations.getMutePreference(id, login) ?: false
        } else {
          if (requested) {
            conversations.muteConversation(id, login)
          } else {
            conversations.unmuteConversation(id, login)
          }
          requested
        }
        ensureActive()
        if (login.matches(secureStorage)) {
          _uiState.update { it.copy(muted = muted, updatingMute = false) }
        }
      } catch (x: Throwable) {
        ensureActive()
        if (login.matches(secureStorage)) {
          _uiState.update { it.copy(updatingMute = false) }
          notices.trySend(x.businessErrorResource() ?: R.string.request_error)
        }
      }
    }
  }

  fun loadGroupDetail() {
    val state = _uiState.value
    if (state.isLoading || state.leftGroup) {
      return
    }
    val pending = state.copy(isLoading = true, error = null)
    _uiState.value = pending
    scope.launch(Dispatchers.IO) {
      try {
        val group = checkNotNull(groupManager.getGroupInfo(groupId))
        val members = groupManager.getGroupMembers(groupId)
        val memberProfiles = resolveMemberProfiles(members)
        val contacts = if (GroupDetailActionPolicy.canInviteMembers(group, pending.currentUserId, members)) {
          contactManager.getContacts()
        } else {
          emptyList()
        }
        ensureActive()
        // A concurrent member or group edit takes precedence over this older snapshot.
        _uiState.update { current ->
          if (current.copy(muted = pending.muted, updatingMute = pending.updatingMute) != pending) {
            current.copy(isLoading = false)
          } else {
            current.copy(group = group, members = members, memberProfiles = memberProfiles, contacts = contacts, isLoading = false)
          }
        }
        if (null == _uiState.value.muted) {
          updateMute(null)
        }
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        ensureActive()
        _uiState.update { current ->
          current.copy(isLoading = false, error = if (current === pending) x.message.orEmpty() else current.error)
        }
      }
    }
  }

  fun inviteMembers(memberIds: List<Int>) {
    val uniqueMemberIds = memberIds.distinct()
    if (uniqueMemberIds.isEmpty()) {
      return
    }
    if (!GroupDetailActionPolicy.canInviteMembers(_uiState.value.group, _uiState.value.currentUserId, _uiState.value.members)) {
      return
    }

    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isInviting = true, error = null)
      try {
        groupManager.inviteMembers(groupId, uniqueMemberIds)
        val members = groupManager.getGroupMembers(groupId)
        _uiState.value = _uiState.value.copy(
          members = members,
          memberProfiles = resolveMemberProfiles(members),
          isInviting = false,
          error = null
        )
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(isInviting = false, error = x.message)
      }
    }
  }

  fun removeMember(member: GroupMemberData) {
    if (!GroupDetailActionPolicy.canRemoveMember(_uiState.value.group, _uiState.value.currentUserId, member)) {
      return
    }
    if (member.userId in _uiState.value.removingMemberIds) {
      return
    }

    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(
        removingMemberIds = _uiState.value.removingMemberIds + member.userId,
        error = null
      )
      try {
        groupManager.removeMember(groupId, member.userId)
        _uiState.value = _uiState.value.copy(
          members = _uiState.value.members.filterNot { it.userId == member.userId },
          memberProfiles = _uiState.value.memberProfiles - member.userId,
          removingMemberIds = _uiState.value.removingMemberIds - member.userId,
          error = null
        )
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(
          removingMemberIds = _uiState.value.removingMemberIds - member.userId,
          error = x.message
        )
      }
    }
  }

  fun updateGroupName(name: String) {
    val trimmedName = name.trim()
    val group = _uiState.value.group ?: return
    if (trimmedName.isEmpty() || trimmedName == group.name) {
      return
    }
    if (!GroupDetailActionPolicy.canEditGroupInfo(group, _uiState.value.currentUserId, _uiState.value.members)) {
      return
    }

    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isSavingName = true, error = null)
      try {
        groupManager.updateGroupName(groupId, trimmedName)
        _uiState.value = _uiState.value.copy(
          group = group.copy(name = trimmedName),
          isSavingName = false,
          error = null
        )
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(isSavingName = false, error = x.message)
      }
    }
  }

  fun updateGroupDescription(description: String) {
    val trimmedDescription = description.trim()
    val group = _uiState.value.group ?: return
    if (trimmedDescription == group.description) {
      return
    }
    if (!GroupDetailActionPolicy.canEditGroupInfo(group, _uiState.value.currentUserId, _uiState.value.members)) {
      return
    }

    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isSavingDescription = true, error = null)
      try {
        groupManager.updateGroupDescription(groupId, trimmedDescription)
        _uiState.value = _uiState.value.copy(
          group = group.copy(description = trimmedDescription),
          isSavingDescription = false,
          error = null
        )
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(isSavingDescription = false, error = x.message)
      }
    }
  }

  fun updateGroupAvatar(data: ByteArray, fileName: String, contentType: String) {
    val group = _uiState.value.group ?: return
    if (data.isEmpty()) {
      return
    }
    if (!GroupDetailActionPolicy.canEditGroupInfo(group, _uiState.value.currentUserId, _uiState.value.members)) {
      return
    }

    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isSavingAvatar = true, error = null)
      try {
        val file = uploadGroupAvatar(data, fileName, contentType)
        val avatarURL = file.publicURL.ifBlank { file.fileId }
        groupManager.updateGroupAvatar(groupId, avatarURL)
        _uiState.value = _uiState.value.copy(
          group = group.copy(avatarURL = avatarURL),
          isSavingAvatar = false,
          error = null
        )
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(isSavingAvatar = false, error = x.message)
      }
    }
  }

  fun exitGroup() {
    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isExiting = true, error = null)
      try {
        when (GroupDetailActionPolicy.exitAction(_uiState.value.group, _uiState.value.currentUserId)) {
          GroupExitAction.DISSOLVE -> groupManager.dissolveGroup(groupId)
          GroupExitAction.LEAVE    -> groupManager.leaveGroup(groupId)
        }
        _uiState.value = _uiState.value.copy(isExiting = false, leftGroup = true)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(isExiting = false, error = x.message)
      }
    }
  }

  private suspend fun uploadGroupAvatar(data: ByteArray, fileName: String, contentType: String): MediaFileData {
    return mediaManager.uploadFile(
      data = data,
      fileName = fileName,
      contentType = contentType,
      purpose = MediaPurpose.MEDIA_PURPOSE_GROUP_AVATAR
    )
  }

  private suspend fun resolveMemberProfiles(members: List<GroupMemberData>): Map<Int, ContactData> {
    if (members.isEmpty()) {
      return emptyMap()
    }
    return runCatching { userManager.batchGetUserInfo(members.map { it.userId }
      .distinct()) }
      .getOrDefault(emptyList())
      .associateBy { it.userId }
  }
}
