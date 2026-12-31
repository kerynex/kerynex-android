package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.MessageContent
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
    val showSenderIdentity: Boolean,
    val showTime: Boolean = true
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
  // The adapter is newest first. Measure from the last visible time, so a busy chat still
  // gets a clock every five minutes and loading older history cannot move existing footers.
  var nextStamp: Long? = null
  var newerSender: Int? = null
  fun day(message: ChatMessageItem) = Instant.ofEpochMilli(message.createdAt)
    .atZone(zoneId)
    .toLocalDate()
    .toEpochDay()
  var currentDay = day(messages.firstOrNull() ?: return@buildList)
  messages.forEachIndexed { index, message ->
    val event = message.content is MessageContent.GroupEvent
    val distance = nextStamp?.minus(message.createdAt)
    val showTime = !event && 0L < message.createdAt && (null == distance || distance !in 0L until MESSAGE_GROUP_WINDOW_MS)
    val showSender = !event && 0 < message.senderId && (showTime || message.senderId != newerSender)
    add(ChatTimelineItem.Message(message, showSender, showTime))
    if (showTime) {
      nextStamp = message.createdAt
    }
    newerSender = if (event) null else message.senderId
    val olderDay = messages.getOrNull(index + 1)
      ?.let(::day)
    if (olderDay != currentDay) {
      add(ChatTimelineItem.DaySeparator(message.createdAt, currentDay))
      nextStamp = null
      newerSender = null
      if (null != olderDay) {
        currentDay = olderDay
      }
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
