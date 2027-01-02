package io.github.kerynex.android.modules.groups

import io.github.kerynex.android.core.MemberRole
import io.github.kerynex.android.core.GroupData
import io.github.kerynex.android.core.GroupMemberData

enum class GroupExitAction {
  LEAVE,
  DISSOLVE
}

object GroupDetailActionPolicy {
  fun exitAction(group: GroupData?, currentUserId: Int): GroupExitAction {
    return if (isOwner(group, currentUserId)) {
      GroupExitAction.DISSOLVE
    } else {
      GroupExitAction.LEAVE
    }
  }

  fun canInviteMembers(group: GroupData?, currentUserId: Int, members: List<GroupMemberData> = emptyList()): Boolean {
    return canEditGroupInfo(group, currentUserId, members)
  }

  fun canEditGroupInfo(group: GroupData?, currentUserId: Int, members: List<GroupMemberData> = emptyList()): Boolean {
    return isOwner(group, currentUserId) || (group != null && currentUserId > 0 &&
      members.any { it.userId == currentUserId && it.role == MemberRole.MEMBER_ROLE_ADMIN })
  }

  fun canRemoveMember(group: GroupData?, currentUserId: Int, member: GroupMemberData): Boolean {
    return isOwner(group, currentUserId) &&
      member.userId != currentUserId &&
      MemberRole.MEMBER_ROLE_OWNER != member.role
  }

  private fun isOwner(group: GroupData?, currentUserId: Int): Boolean {
    return null != group && 0 < currentUserId && group.ownerId == currentUserId
  }
}
