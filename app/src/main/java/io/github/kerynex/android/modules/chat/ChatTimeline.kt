package io.github.kerynex.android.modules.chat

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

internal sealed interface ChatTimelineItem {
  val stableId: String

  data class Message(
    val message: ChatMessageItem,
    val showSenderIdentity: Boolean
  ) : ChatTimelineItem {
    override val stableId: String = message.stableId
  }

  data class DaySeparator(
    val timestamp: Long,
    val epochDay: Long
  ) : ChatTimelineItem {
    override val stableId: String = "day:$epochDay"
  }
}

internal fun buildChatTimeline(
  messages: List<ChatMessageItem>,
  zoneId: ZoneId
): List<ChatTimelineItem> = buildList {
  messages.forEachIndexed { index, message ->
    val olderMessage = messages.getOrNull(index + 1)
    val messageDay = Instant.ofEpochMilli(message.createdAt)
      .atZone(zoneId)
      .toLocalDate()
    val olderDay = olderMessage?.let {
      Instant.ofEpochMilli(it.createdAt)
        .atZone(zoneId)
        .toLocalDate()
    }
    val showSenderIdentity = 0 < message.senderId && (
      null == olderMessage ||
        olderMessage.senderId != message.senderId ||
        messageDay != olderDay ||
        kotlin.math.abs(message.createdAt - olderMessage.createdAt) > MESSAGE_GROUP_WINDOW_MS
      )
    add(ChatTimelineItem.Message(message, showSenderIdentity))

    if (null == olderDay || messageDay != olderDay) {
      add(ChatTimelineItem.DaySeparator(message.createdAt, messageDay.toEpochDay()))
    }
  }
}

internal fun findNewestOutgoingLocalMessageId(
  messages: List<ChatMessageItem>,
  currentUserId: Int
): Long? = messages
  .asSequence()
  .filterIsInstance<ChatMessageItem.Local>()
  .filter { 0 >= currentUserId || it.senderId == currentUserId }
  .maxOfOrNull { it.data.clientMessageId }

internal fun formatChatDay(
  timestamp: Long,
  now: Long,
  zoneId: ZoneId,
  locale: Locale,
  todayLabel: String,
  yesterdayLabel: String,
  monthDay: String
): String {
  val date = Instant.ofEpochMilli(timestamp)
    .atZone(zoneId)
    .toLocalDate()
  val today = Instant.ofEpochMilli(now)
    .atZone(zoneId)
    .toLocalDate()
  return when (ChronoUnit.DAYS.between(date, today)) {
    0L   -> todayLabel
    1L   -> yesterdayLabel
    else -> if (date.year == today.year) {
      DateTimeFormatter.ofPattern(
        monthDay,
        locale
      )
        .format(date)
    } else {
      DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        .withLocale(locale)
        .format(date)
    }
  }
}

private const val MESSAGE_GROUP_WINDOW_MS = 5 * 60_000L

internal fun streamContentUsesMarkdown(contentType: String): Boolean =
  contentType
    .substringBefore(';')
    .trim()
    .equals("text/markdown", ignoreCase = true)
