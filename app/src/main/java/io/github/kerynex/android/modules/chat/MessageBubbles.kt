package io.github.kerynex.android.modules.chat

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.Spannable
import android.text.SpannableString
import android.text.method.LinkMovementMethod
import android.text.style.*
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import androidx.core.view.setPadding
import coil3.load
import com.shared.v1.MessageEntityType.*
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import io.noties.markwon.Markwon
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.image.ImagesPlugin
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.*

internal fun Context.openLink(url: String) {
  runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { notice(getString(R.string.error_unknown)) }
}

internal fun Context.richText(content: MessageContent.Text, mention: (Int) -> Unit, link: (String) -> Unit = ::openLink): TextView {
  val styled = SpannableString(content.text)
  val used = mutableListOf<IntRange>()
  withDetectedLinks(content.text, content.entities).forEach { entity ->
    val start = entity.offset
    val end = start + entity.length
    if (0 > start || end <= start || end > content.text.length) {
      return@forEach
    }
    val text = content.text.substring(start, end)
    val style = when (entity.type) {
      MESSAGE_ENTITY_TYPE_BOLD                                 -> StyleSpan(Typeface.BOLD)
      MESSAGE_ENTITY_TYPE_ITALIC                               -> StyleSpan(Typeface.ITALIC)
      MESSAGE_ENTITY_TYPE_CODE                                 -> TypefaceSpan("monospace")
      MESSAGE_ENTITY_TYPE_MENTION, MESSAGE_ENTITY_TYPE_HASHTAG -> ForegroundColorSpan(colors.primary)
      else                                                     -> null
    }
    if (null != style) {
      styled.setSpan(style, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    val destination = when (entity.type) {
      MESSAGE_ENTITY_TYPE_URL   -> safeWebLink(entity.value.ifBlank { text })
      MESSAGE_ENTITY_TYPE_EMAIL -> text.takeIf { android.util.Patterns.EMAIL_ADDRESS.matcher(it).matches() }?.let { "mailto:$it" }
      MESSAGE_ENTITY_TYPE_PHONE -> entity.value.ifBlank { text }.takeIf { it.matches(Regex("[+0-9() .-]+")) }?.let { "tel:$it" }
      else                      -> null
    }
    val user = MESSAGE_ENTITY_TYPE_MENTION == entity.type && !entity.isAll && 0 < entity.userId
    if ((user || null != destination) && used.none { start <= it.last && end > it.first }) {
      used.add(start until end)
      styled.setSpan(object : ClickableSpan() {
        override fun onClick(widget: View) {
          if (user) {
            mention(entity.userId)
          } else {
            destination?.let(link)
          }
        }
      }, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
  }
  return label(styled, 16).apply {
    if (used.isNotEmpty()) {
      this.movementMethod = LinkMovementMethod.getInstance()
      setLinkTextColor(colors.primary)
    }
  }
}

internal class MessageBubbles(
  private val host: Context,
  private val scope: CoroutineScope,
  private val presenter: ChatPresenter,
  private val reactions: ReactionsPresenter,
  private val media: MediaViewer,
  private val actions: (ChatMessageItem.Remote) -> Unit,
  private val save: (MessageContent.File) -> Unit,
  private val mini: (Int, String) -> Unit
) {
  private val markdown by lazy {
    Markwon.builder(host)
      .usePlugin(StrikethroughPlugin.create())
      .usePlugin(TablePlugin.create(host))
      .usePlugin(ImagesPlugin.create())
      .usePlugin(object : io.noties.markwon.AbstractMarkwonPlugin() {
        override fun configureConfiguration(builder: io.noties.markwon.MarkwonConfiguration.Builder) {
          builder.linkResolver { _, link -> safeWebLink(link)?.let(host::openLink) }
        }
      }).build()
  }
  private val cards = android.util.LruCache<String, CardModel>(32)

  fun key(row: ChatTimelineItem.Message, state: ChatUiState): Any {
    val item = row.message
    val media = when (val content = item.content) {
      is MessageContent.Image -> state.mediaURLs[content.fileId]
      is MessageContent.Video -> state.mediaURLs[content.fileId] to state.mediaURLs[content.thumbnailFileId]
      is MessageContent.Audio -> state.mediaURLs[content.fileId]
      is MessageContent.Card  -> state.mediaURLs
      else                    -> null
    }
    return listOf(row, item.senderId == state.currentUserId, state.isGroupConversation, state.senderNames[item.senderId],
      state.senderAvatarURLs[item.senderId], media, state.pendingMessageActionId == (item as? ChatMessageItem.Remote)?.data?.messageId)
  }

  fun create(row: ChatTimelineItem.Message, state: ChatUiState): View = with(host) {
    val item = row.message
    val remote = item as? ChatMessageItem.Remote
    val event = item.content as? MessageContent.GroupEvent
    if (null != event) {
      return@with label(groupEventText(event, state.senderNames), 13, colors.onSurfaceVariant).center().apply { pad(18, 9) }
    }
    val own = item.senderId == state.currentUserId
    val sender = state.senderNames[item.senderId] ?: getString(R.string.chat_user_fallback, item.senderId)
    val container = row().apply {
      this.gravity = (if (own) Gravity.END else Gravity.START) or Gravity.TOP
      setPadding(dp(if (own) 52 else 12), dp(if (row.showSenderIdentity) 9 else 2), dp(if (own) 12 else 52), dp(2))
    }
    if (!own && state.isGroupConversation) {
      container.put(if (row.showSenderIdentity) avatar(sender, state.senderAvatarURLs[item.senderId], 34) else Space(host), dp(40))
    }
    val bubble = container.put(column().apply {
      this.background = box(if (own) colors.primaryContainer else colors.surface, 18)
      pad(13, 9)
    })
    if (!own && row.showSenderIdentity && state.isGroupConversation) {
      bubble.put(label(sender, 13, colors.primary, true))
    }
    item.replyToMessageId?.let { id ->
      val preview = item.replyPreview
      val reference = preview?.let { it.senderNickname + "  " + it.text } ?: getString(R.string.chat_reply_reference, id)
      bubble.put(label(reference, 13, colors.secondary).single().apply {
        setOnClickListener { presenter.revealMessage(id) }
      })
    }
    val content = content(item, state)
    bubble.put(content, WRAP_CONTENT, gap = 2)
    val tag = bubble.put(row(), gap = 3)
    tag.gravity = Gravity.END or Gravity.CENTER_VERTICAL
    if (item.edited) {
      tag.put(label(getString(R.string.message_edited) + "  ", 11, colors.secondary))
    }
    tag.put(label(item.createdAt.formatMessageTime(), 11, colors.onSurfaceVariant))
    if (item is ChatMessageItem.Local) {
      if (MessageSendState.FAILED == item.sendState) {
        tag.put(action(getString(R.string.chat_send_retry)) { presenter.retryMessage(item.data.clientMessageId) })
      } else if (MessageSendState.SENDING == item.sendState) {
        tag.put(label(getString(R.string.chat_send_state_sending), 11, colors.secondary), gap = 4)
      }
    }
    if (null != remote && state.pendingMessageActionId != remote.data.messageId) {
      val listener = View.OnLongClickListener {
        actions(remote)
        true
      }
      bubble.setOnLongClickListener(listener)
      content.setOnLongClickListener(listener)
      val counts = remote.data.reactions?.state?.countsList.orEmpty()
      if (counts.isNotEmpty()) {
        val chips = row()
        counts.forEach { reaction ->
          val emoji = reaction.emoji
          val active = emoji in remote.data.reactions?.selectedEmojisList.orEmpty()
          chips.put(label(emoji + " " + reaction.count, 13, colors.primary).apply {
            press(if (active) colors.tertiaryContainer else colors.surfaceVariant) { reactions.toggle(remote.data, emoji) }
            pad(8, 6)
            setOnLongClickListener {
              reactions.details(remote.data, emoji)
              true
            }
          }, gap = 3)
        }
        bubble.put(HorizontalScrollView(host).apply { addView(chips) }, gap = 4)
      }
    }
    container
  }

  private fun formatted(text: String): TextView {
    val view = host.label(text)
    val job = scope.launch {
      val result = withContext(Dispatchers.Default) { markdown.toMarkdown(text) }
      markdown.setParsedMarkdown(view, result)
    }
    view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
      override fun onViewAttachedToWindow(view: View) {}
      override fun onViewDetachedFromWindow(view: View) {
        job.cancel()
        view.removeOnAttachStateChangeListener(this)
      }
    })
    return view
  }

  private fun content(item: ChatMessageItem, state: ChatUiState): View = with(host) {
    if (item.recalled) {
      return@with label(getString(R.string.message_recalled), 14, colors.secondary)
    }
    fun url(id: String): String? {
      val resolved = state.mediaURLs[id]
      if (null == resolved && id.isNotBlank()) {
        presenter.resolveMediaURL(id)
      }
      return resolved
    }
    when (val body = item.content) {
      is MessageContent.Text     -> richText(body, presenter::showMentionedUser)
      is MessageContent.Markdown -> formatted(body.text)
      is MessageContent.Stream   -> column().apply {
        if (body.accumulatedText.isNotEmpty()) {
          put(if (streamContentUsesMarkdown(body.contentType)) formatted(body.accumulatedText) else label(body.accumulatedText))
        }
        if (MessageStreamPhase.ERROR == body.phase) {
          put(label(body.errorMessage?.ifBlank { null } ?: getString(R.string.message_stream_interrupted), 13, colors.error))
        } else if (!body.phase.isTerminal) {
          put(label(getString(R.string.message_stream_generating), 13, colors.primary))
        }
      }
      is MessageContent.Image    -> {
        val source = url(body.fileId)
        ImageView(host).apply {
          this.minimumWidth = dp(202)
          this.minimumHeight = dp(202 * body.height.coerceAtLeast(1) / body.width.coerceAtLeast(1)).coerceIn(dp(90), dp(290))
          this.maxHeight = dp(290)
          this.adjustViewBounds = true
          this.contentDescription = getString(R.string.conversations_preview_image)
          load(source)
          setOnClickListener { source?.let(media::image) ?: presenter.resolveMediaURL(body.fileId) }
        }
      }
      is MessageContent.Audio    -> column().apply {
        val source = url(body.fileId)
        put(action("▶  " + getString(R.string.voice_message) + "  " + body.durationMs / 1000 + " s") {
          source?.let(media::play) ?: presenter.resolveMediaURL(body.fileId)
        })
        body.transcript?.let { put(label(it, 14)) }
      }
      is MessageContent.Video    -> column().apply {
        val source = url(body.fileId)
        if (body.thumbnailFileId.isNotBlank()) {
          put(ImageView(host).apply { load(url(body.thumbnailFileId)) }, dp(205), dp(126))
        }
        put(action("▶  " + getString(R.string.conversations_preview_video) + "  " + body.durationMs / 1000 + " s") {
          source?.let(media::play) ?: presenter.resolveMediaURL(body.fileId)
        })
      }
      is MessageContent.File     -> action(body.name + " · " + formatFileSize(body.size)) { save(body) }
      is MessageContent.Card     -> {
        val model = cards.get(item.stableId)?.takeIf { it.source == body.json } ?: CardModel(body.json).also { cards.put(item.stableId, it) }
        val message = (item as? ChatMessageItem.Remote)?.data?.messageId
        model.view(host, body.fallbackText, ::url, media::play, mini) { verb, data ->
          message?.let { presenter.submitCardAction(it, verb, data) }
        }
      }
      MessageContent.Recalled    -> label(getString(R.string.message_recalled))
      else                       -> label(getString(R.string.message_unsupported))
    }
  }
}

private fun Context.groupEventText(event: MessageContent.GroupEvent, memberNames: Map<Int, String>): String {
  fun name(userId: Int): String = memberNames[userId]
    ?: resources.getString(R.string.chat_user_fallback, userId)
  val members = event.memberIds.joinToString(", ") { name(it) }
  return when (event.type) {
    GroupEventType.MEMBER_JOINED      -> event.inviterId?.let { inviterId ->
      getString(R.string.group_event_invited, name(inviterId), members)
    } ?: getString(R.string.group_event_joined, members)
    GroupEventType.MEMBER_LEFT        -> getString(
      R.string.group_event_left,
      event.memberIds.firstOrNull()?.let(::name).orEmpty()
    )
    GroupEventType.MEMBER_REMOVED     -> event.operatorId?.let { operatorId ->
      getString(R.string.group_event_removed_by, name(operatorId), members)
    } ?: getString(R.string.group_event_removed, members)
    GroupEventType.GROUP_INFO_CHANGED -> {
      val field = when (event.changedField) {
        "name"        -> getString(R.string.group_event_field_name)
        "avatar"      -> getString(R.string.group_event_field_avatar)
        "description" -> getString(R.string.group_event_field_description)
        else          -> getString(R.string.group_event_field_information)
      }
      event.operatorId?.let { operatorId ->
        getString(R.string.group_event_changed_by, name(operatorId), field)
      } ?: getString(R.string.group_event_changed, field)
    }
    GroupEventType.UNKNOWN            -> getString(R.string.message_group_update)
  }
}

private fun formatFileSize(bytes: Long): String {
  return when {
    1024 > bytes               -> "$bytes B"
    1024 > bytes * 1024        -> "${bytes / 1024} KB"
    1024 > bytes * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
    else                       -> "${bytes / (1024 * 1024 * 1024)} GB"
  }
}

private fun Long.formatMessageTime(): String {
  if (0L >= this) {
    return ""
  }
  return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(this))
}
