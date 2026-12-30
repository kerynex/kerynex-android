package io.github.kerynex.android.client

import io.github.kerynex.android.core.TextEntityData
import com.shared.v1.HashtagEntity
import com.shared.v1.MentionEntity
import com.shared.v1.MessageEntity
import io.github.kerynex.android.core.MessageEntityType
import com.shared.v1.PhoneEntity
import com.shared.v1.UrlEntity

internal fun MessageEntity.toTextEntityData() = TextEntityData(
  type = MessageEntityType.forNumber(typeValue) ?: MessageEntityType.MESSAGE_ENTITY_TYPE_UNSPECIFIED,
  offset = offset, length = length,
  userId = mention.userId, isAll = mention.isAll,
  value = when (dataCase) {
    MessageEntity.DataCase.URL     -> url.url
    MessageEntity.DataCase.PHONE   -> phone.phoneNumber
    MessageEntity.DataCase.HASHTAG -> hashtag.tag
    else                           -> ""
  }
)

internal fun TextEntityData.toProto(): MessageEntity = MessageEntity.newBuilder()
  .setTypeValue(type.number)
  .setOffset(offset)
  .setLength(length)
  .apply {
    when (this@toProto.type) {
      MessageEntityType.MESSAGE_ENTITY_TYPE_MENTION ->
        this.setMention(MentionEntity.newBuilder()
          .setUserId(userId)
          .setIsAll(isAll))
      MessageEntityType.MESSAGE_ENTITY_TYPE_URL     -> this.setUrl(UrlEntity.newBuilder()
        .setUrl(value))
      MessageEntityType.MESSAGE_ENTITY_TYPE_PHONE   -> this.setPhone(PhoneEntity.newBuilder()
        .setPhoneNumber(value))
      MessageEntityType.MESSAGE_ENTITY_TYPE_HASHTAG -> this.setHashtag(HashtagEntity.newBuilder()
        .setTag(value))
      else                                          -> Unit
    }
  }
  .build()
