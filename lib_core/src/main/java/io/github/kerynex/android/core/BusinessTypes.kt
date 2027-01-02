package io.github.kerynex.android.core

enum class ConversationType(val number: Int) {
  CONVERSATION_TYPE_UNSPECIFIED(0),
  CONVERSATION_TYPE_PRIVATE(1),
  CONVERSATION_TYPE_GROUP(2),
  UNRECOGNIZED(-1);

  companion object {
    fun forNumber(number: Int) = entries.firstOrNull { it.number == number }
  }
}

enum class MediaPurpose(val number: Int) {
  MEDIA_PURPOSE_UNSPECIFIED(0),
  MEDIA_PURPOSE_AVATAR(1),
  MEDIA_PURPOSE_GROUP_AVATAR(2),
  MEDIA_PURPOSE_MESSAGE(3),
  UNRECOGNIZED(-1);

  companion object {
    fun forNumber(number: Int) = entries.firstOrNull { it.number == number }
  }
}

enum class AccountType(val number: Int) {
  ACCOUNT_TYPE_UNSPECIFIED(0),
  ACCOUNT_TYPE_USER(1),
  ACCOUNT_TYPE_AGENT(2),
  UNRECOGNIZED(-1);

  companion object {
    fun forNumber(number: Int) = entries.firstOrNull { it.number == number }
  }
}

enum class MemberRole(val number: Int) {
  MEMBER_ROLE_UNSPECIFIED(0),
  MEMBER_ROLE_OWNER(1),
  MEMBER_ROLE_MEMBER(2),
  MEMBER_ROLE_ADMIN(3),
  UNRECOGNIZED(-1);

  companion object {
    fun forNumber(number: Int) = entries.firstOrNull { it.number == number }
  }
}

enum class MessageEntityType(val number: Int) {
  MESSAGE_ENTITY_TYPE_UNSPECIFIED(0),
  MESSAGE_ENTITY_TYPE_MENTION(1),
  MESSAGE_ENTITY_TYPE_URL(2),
  MESSAGE_ENTITY_TYPE_PHONE(3),
  MESSAGE_ENTITY_TYPE_HASHTAG(4),
  MESSAGE_ENTITY_TYPE_EMAIL(5),
  MESSAGE_ENTITY_TYPE_BOLD(6),
  MESSAGE_ENTITY_TYPE_ITALIC(7),
  MESSAGE_ENTITY_TYPE_CODE(8),
  UNRECOGNIZED(-1);

  companion object {
    fun forNumber(number: Int) = entries.firstOrNull { it.number == number }
  }
}

data class ReactionConfig(val enabled: Boolean = false, val emojisList: List<String> = emptyList(), val maxPerUser: Int = 0) {
  companion object {
    fun getDefaultInstance() = ReactionConfig()
  }
}

data class ReactionCount(val emoji: String, val count: Int)
data class ReactionSummary(val countsList: List<ReactionCount>)
class ReactionData internal constructor(
  val state: ReactionSummary,
  val selectedEmojisList: List<String>,
  internal val encoded: ByteArray
) {
  override fun equals(other: Any?) = other is ReactionData && encoded.contentEquals(other.encoded)
  override fun hashCode() = encoded.contentHashCode()
}

internal fun com.shared.v1.MessageReactionView.toReactionData() = ReactionData(
  ReactionSummary(state.countsList.map { ReactionCount(it.emoji, it.count) }),
  selectedEmojisList.toList(),
  toByteArray()
)

data class Reactor(val userId: Int, val username: String, val nickname: String)
data class ReactorBatch(val usersList: List<Reactor>, val nextUserId: Int, val hasMore: Boolean)
