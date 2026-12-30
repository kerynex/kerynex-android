package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.MessageEntityType
import io.github.kerynex.android.core.TextEntityData
import io.github.kerynex.android.core.adjustTextEntities

data class MentionCandidate(val userId: Int, val name: String, val isAll: Boolean = false)
internal data class MentionQuery(val start: Int, val end: Int, val filter: String)

internal fun mentionQuery(value: TextFieldValue): MentionQuery? {
  if (!value.selection.collapsed || null != value.composition) {
    return null
  }
  val end = value.selection.start
  val start = value.text.lastIndexOf('@', (end - 1).coerceAtLeast(0))
  if (0 > start || start >= end || (0 < start && !value.text[start - 1].isWhitespace())) {
    return null
  }
  val filter = value.text.substring(start + 1, end)
  if (filter.any { it.isWhitespace() || it == '@' }) {
    return null
  }
  return MentionQuery(start, end, filter)
}

internal fun insertMention(
  value: TextFieldValue,
  entities: List<TextEntityData>,
  candidate: MentionCandidate
): Pair<TextFieldValue, List<TextEntityData>> {
  val query = mentionQuery(value) ?: return value to entities
  val label = "@${candidate.name}"
  val text = value.text.replaceRange(query.start, query.end, "$label ")
  val updated = adjustTextEntities(value.text, text, entities) + TextEntityData(
    MessageEntityType.MESSAGE_ENTITY_TYPE_MENTION, query.start, label.length,
    userId = candidate.userId, isAll = candidate.isAll
  )
  return TextFieldValue(text, TextRange(query.start + label.length + 1)) to updated
}
