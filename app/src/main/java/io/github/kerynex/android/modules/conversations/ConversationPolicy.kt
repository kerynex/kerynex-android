package io.github.kerynex.android.modules.conversations

import io.github.kerynex.android.core.PreviewKey
import io.github.kerynex.android.R
import io.github.kerynex.android.core.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal enum class ConversationListPhase {
  LOADING,
  ERROR,
  EMPTY,
  CONTENT
}

internal fun resolveConversationListPhase(state: ConversationListUiState): ConversationListPhase =
  when {
    state.conversations.isNotEmpty()                             -> ConversationListPhase.CONTENT
    state.isLoading || state.isSyncing || state.isPullRefreshing -> ConversationListPhase.LOADING
    null != state.error                                          -> ConversationListPhase.ERROR
    else                                                         -> ConversationListPhase.EMPTY
  }

internal fun formatConversationTime(
  timestamp: Long,
  now: Long,
  zoneId: ZoneId,
  locale: Locale,
  yesterdayLabel: String
): String {
  if (0L >= timestamp) {
    return ""
  }

  val messageDateTime = Instant.ofEpochMilli(timestamp)
    .atZone(zoneId)
  val nowDateTime = Instant.ofEpochMilli(now)
    .atZone(zoneId)
  val messageDate = messageDateTime.toLocalDate()
  val today = nowDateTime.toLocalDate()
  val daysAgo = ChronoUnit.DAYS.between(messageDate, today)

  val pattern = when {
    messageDate == today           -> "HH:mm"
    1L == daysAgo                  -> return yesterdayLabel
    daysAgo in 2L..6L              -> "EEE"
    messageDate.year == today.year -> "MM/dd"
    else                           -> "yyyy/MM/dd"
  }
  return messageDateTime.format(DateTimeFormatter.ofPattern(pattern, locale))
}

internal fun ConversationData.displayTitle(context: android.content.Context): String {
  displayName?.takeIf { it.isNotBlank() }
    ?.let { return it }
  return when {
    0 < peerId                                                                 -> context.getString(R.string.conversations_user_fallback, peerId)
    io.github.kerynex.android.core.ConversationType.CONVERSATION_TYPE_GROUP == conversationType -> context.getString(R.string.conversations_group_fallback, conversationId)
    else                                                                       -> context.getString(R.string.conversations_unknown_fallback, conversationId.takeLast(6))
  }
}

internal fun ConversationData.localizedPreviewText(context: android.content.Context): String {
  draft?.takeIf { it.isNotBlank() }
    ?.let { return context.getString(R.string.conversations_draft, it) }
  val preview = (localPreview?.content?.previewText() ?: lastMessageContent)?.takeIf { it.isNotBlank() }
    ?: return context.getString(R.string.conversations_no_preview)
  val label = localizedMessage(context, preview)
  return when (localPreview?.sendState) {
    MessageSendState.SENDING -> context.getString(R.string.conversations_sending, label)
    MessageSendState.FAILED  -> context.getString(R.string.conversations_send_failed, label)
    else                     -> label
  }
}

internal fun localizedMessage(context: android.content.Context, preview: String): String = when {
    preview == PreviewKey.IMAGE            -> context.getString(R.string.conversations_preview_image)
    preview == PreviewKey.AUDIO            -> context.getString(R.string.conversations_preview_audio)
    preview == PreviewKey.VIDEO            -> context.getString(R.string.conversations_preview_video)
    preview == PreviewKey.CARD             -> context.getString(R.string.conversations_preview_card)
    preview == PreviewKey.GROUP     -> context.getString(R.string.conversations_preview_group_update)
    preview == PreviewKey.RECALLED -> context.getString(R.string.conversations_preview_recalled)
    preview == PreviewKey.MESSAGE          -> context.getString(R.string.conversations_preview_message)
    preview.startsWith(PreviewKey.FILE)   -> context.getString(
      R.string.conversations_preview_file,
      preview.removePrefix(PreviewKey.FILE)
    )
    preview == PreviewKey.STREAM || preview == PreviewKey.PENDING -> context.getString(R.string.message_stream_generating)
    preview == PreviewKey.ERROR -> context.getString(R.string.message_stream_interrupted)
    else -> preview
  }
