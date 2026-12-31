package io.github.kerynex.android.core

import io.github.kerynex.android.core.ConversationType
import io.github.kerynex.android.core.MemberRole

// Auth
data class LoginResult(
  val userId: Int,
  val accessToken: String,
  val refreshToken: String,
  val expiresIn: Int,
  val isNewUser: Boolean = false
)

data class ClientConfigData(
  val phoneEnabled: Boolean,
  val emailEnabled: Boolean,
  val wsURL: String?,
  val reactions: io.github.kerynex.android.core.ReactionConfig = io.github.kerynex.android.core.ReactionConfig.getDefaultInstance()
)

data class VerifyCodeData(
  val verifyToken: String,
  val expiresIn: Int
)

// Conversations
data class ConversationData(
  val conversationId: String,
  val conversationType: ConversationType,
  val peerId: Int,
  val displayName: String?,
  val avatarURL: String?,
  val lastMessageId: Long,
  val lastMessageTime: Long,
  val lastMessageContent: String?,
  val isMuted: Boolean,
  val lastReadMessageId: Long,
  val localPreview: LocalMessageData? = null,
  val draft: String? = null
) {
  val unreadCount: Long get() = (lastMessageId - lastReadMessageId).coerceAtLeast(0)
  val activityTime: Long get() = maxOf(lastMessageTime, localPreview?.createdAt ?: 0L)
}

data class ConversationPageData(
  val conversations: List<ConversationData>,
  val hasMore: Boolean
)

// Messages
sealed interface MessageContent {
  data class Text(val text: String, val entities: List<TextEntityData> = emptyList()) : MessageContent
  data class Image(
    val fileId: String,
    val width: Int,
    val height: Int,
    val sizeBytes: Long = 0,
    val format: String = "",
    val thumbnailFileId: String = ""
  ) : MessageContent
  data class Audio(
    val fileId: String,
    val durationMs: Int,
    val sizeBytes: Long = 0,
    val transcript: String? = null
  ) : MessageContent
  data class Video(
    val fileId: String,
    val durationMs: Int,
    val width: Int = 0,
    val height: Int = 0,
    val thumbnailFileId: String = "",
    val sizeBytes: Long = 0
  ) : MessageContent
  data class File(val fileId: String, val name: String, val size: Long, val mimeType: String = "") : MessageContent
  data class Markdown(val text: String) : MessageContent
  data class Card(val json: String, val fallbackText: String = "") : MessageContent
  data class Stream(
    val phase: MessageStreamPhase,
    val sequence: Int = 0,
    val delta: String = "",
    val contentType: String = "",
    val accumulatedText: String = "",
    val errorMessage: String? = null
  ) : MessageContent
  data class GroupEvent(
    val groupId: Int,
    val type: GroupEventType,
    val memberIds: List<Int> = emptyList(),
    val inviterId: Int? = null,
    val operatorId: Int? = null,
    val changedField: String? = null
  ) : MessageContent
  data object Recalled : MessageContent
  data object Unknown : MessageContent
}

enum class MessageStreamPhase(val code: Int) {
  UNSPECIFIED(0),
  START(1),
  DELTA(2),
  END(3),
  ERROR(4);

  val isTerminal: Boolean
    get() = this == END || this == ERROR

  companion object {
    fun fromCode(code: Int): MessageStreamPhase = entries.firstOrNull { it.code == code } ?: UNSPECIFIED
  }
}

enum class GroupEventType {
  MEMBER_JOINED,
  MEMBER_LEFT,
  MEMBER_REMOVED,
  GROUP_INFO_CHANGED,
  UNKNOWN
}

data class MessageData(
  val conversationId: String,
  val messageId: Long,
  val senderId: Int,
  val content: MessageContent,
  val replyToMessageId: Long?,
  val replyContext: MessageReplyContextData?,
  val createdAt: Long,
  val edited: Boolean,
  val recalled: Boolean,
  val reactions: ReactionData? = null,
  val clientMessageId: Long = 0L,
  val metadata: Map<String, String> = emptyMap(),
  val updatedAt: Long? = null,
  val threadRootId: Long? = null
)

data class MessageTimelineData(
  val remote: List<MessageData>,
  val local: List<LocalMessageData>
)

data class MessagePageData(
  val messages: List<MessageData>,
  val relatedUsers: List<ContactData>,
  val hasMore: Boolean
)

data class MessageReplyContextData(
  val messageId: Long,
  val senderId: Int,
  val senderNickname: String,
  val contentPreview: String
)

enum class MessageSendState(val code: Int) {
  SENDING(0),
  FAILED(1),
  SENT(2);

  companion object {
    fun fromCode(code: Int): MessageSendState =
      entries.firstOrNull { it.code == code } ?: FAILED
  }
}

data class LocalMessageData(
  val clientMessageId: Long,
  val conversationId: String,
  val serverMessageId: Long?,
  val senderId: Int,
  val content: MessageContent,
  val replyToMessageId: Long?,
  val createdAt: Long,
  val sendState: MessageSendState
)

data class MessageSearchResultData(
  val conversationId: String,
  val messageId: Long,
  val senderId: Int,
  val textSnippet: String,
  val createdAt: Long
)

// Contacts
data class ContactData(
  val userId: Int,
  val username: String,
  val nickname: String,
  val avatarURL: String,
  val alias: String?,
  val signature: String = "",
  val accountType: AccountType = AccountType.ACCOUNT_TYPE_UNSPECIFIED
)

data class ContactRelationship(
  val isContact: Boolean,
  val alias: String?,
  val blocked: Boolean,
  val muted: Boolean?
)

data class PendingRequestData(
  val requestId: Long,
  val fromUserId: Int,
  val toUserId: Int,
  val message: String?,
  val status: Int,
  val createdAt: Long
)

// Groups
data class GroupData(
  val groupId: Int,
  val name: String,
  val avatarURL: String,
  val description: String,
  val ownerId: Int,
  val status: Int
)

data class GroupMemberData(
  val userId: Int,
  val role: MemberRole,
  val joinedAt: Long,
  val displayName: String
)

// User Profile
data class ProfileData(
  val userId: Int,
  val username: String,
  val nickname: String,
  val avatarURL: String,
  val signature: String,
  val phone: String?,
  val email: String?
)

data class DeviceData(
  val deviceId: String,
  val deviceType: Int,
  val deviceName: String,
  val deviceModel: String,
  val osVersion: String,
  val appVersion: String,
  val sessionId: String,
  val loginAt: Long,
  val lastActiveAt: Long,
  val isCurrent: Boolean,
  val loginIP: String = ""
)

// Media
data class MediaFileData(
  val fileId: String,
  val fileName: String,
  val contentType: String,
  val size: Long,
  val width: Int,
  val height: Int,
  val durationMs: Long,
  val thumbnailFileId: String,
  val publicURL: String
)

// Agents
data class AgentInfoData(
  val userId: Int,
  val username: String,
  val nickname: String,
  val avatarURL: String,
  val signature: String,
  val isSystemAgent: Boolean,
  val miniAppEnabled: Boolean,
  val miniAppURL: String,
  val miniAppPermissions: Int,
  val commands: List<AgentCommandData>,
  val createdAt: Long,
  val status: Int = 0
)

data class AgentCommandData(
  val command: String,
  val description: String
)

data class MiniAppLaunchResult(
  val initData: String,
  val miniAppURL: String
)
