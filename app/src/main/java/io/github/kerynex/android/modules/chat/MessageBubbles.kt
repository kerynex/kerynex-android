package io.github.kerynex.android.modules.chat

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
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
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.target.DrawableImageViewTarget
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.core.MessageEntityType.*
import io.github.kerynex.android.ktv.dpi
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
  runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    .onFailure { notice(getString(R.string.error_unknown)) }
}

internal fun Context.richText(content: MessageContent.Text, mention: (Int) -> Unit, link: (String) -> Unit = ::openLink): TextView {
  val styled = SpannableString(content.text)
  val used = mutableListOf<IntRange>()
  withDetectedLinks(content.text, content.entities)
    .forEach { entity ->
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
        MESSAGE_ENTITY_TYPE_EMAIL -> text.takeIf { android.util.Patterns.EMAIL_ADDRESS.matcher(it)
          .matches() }
          ?.let { "mailto:$it" }
        MESSAGE_ENTITY_TYPE_PHONE -> entity.value.ifBlank { text }
          .takeIf { it.matches(Regex("[+0-9() .-]+")) }
          ?.let { "tel:$it" }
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
  return label(styled, 16)
    .apply {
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
      .usePlugin(ImagesPlugin.create()
        .addSchemeHandler(object : io.noties.markwon.image.SchemeHandler() {
          override fun supportedSchemes() = setOf("https", "http")

          override fun handle(raw: String, uri: Uri): io.noties.markwon.image.ImageItem {
            // Markwon requests streams from its worker pool. Reuse the same disk cache as avatars and cards.
            val file = kotlinx.coroutines.runBlocking {
              io.github.kerynex.android.core.MediaCache.remote(host.applicationContext, uri.toString())
            }
            val type = java.net.URLConnection.guessContentTypeFromName(uri.path.orEmpty()) ?: "image/*"
            return io.noties.markwon.image.ImageItem.withDecodingNeeded(type, file.inputStream())
          }
        }))
      .usePlugin(object : io.noties.markwon.AbstractMarkwonPlugin() {
        override fun configureConfiguration(builder: io.noties.markwon.MarkwonConfiguration.Builder) {
          builder.linkResolver { _, link -> safeWebLink(link)
            ?.let(host::openLink) }
        }
      })
      .build()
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
      return@with label(groupEventText(event, state.senderNames), 14, colors.onSurfaceVariant)
        .center()
        .apply { pad(18, 10) }
    }
    val own = item.senderId == state.currentUserId
    val sender = state.senderNames[item.senderId] ?: getString(R.string.chat_user_fallback, item.senderId)
    val container = row()
      .apply {
        this.gravity = (if (own) Gravity.END else Gravity.START) or Gravity.TOP
        setPadding((if (own) 52 else 12).dpi, (if (row.showSenderIdentity) 10 else 2).dpi, (if (own) 12 else 52).dpi, 2.dpi)
      }
    if (!own && state.isGroupConversation) {
      container.put(if (row.showSenderIdentity) avatar(sender, state.senderAvatarURLs[item.senderId], 34) else Space(host), 40.dpi)
    }
    val bubble = container.put(column()
      .apply {
        this.background = box(if (own) colors.primaryContainer else colors.surface, 18)
        pad(14, 10)
      })
    if (!own && row.showSenderIdentity && state.isGroupConversation) {
      bubble.put(label(sender, 14, colors.primary, true))
    }
    item.replyToMessageId?.let { id ->
      val preview = item.replyPreview
      val reference = preview?.let { getString(R.string.details_pair, it.senderNickname, io.github.kerynex.android.modules.conversations.localizedMessage(host, it.text)) } ?: getString(R.string.chat_reply_reference, id)
      bubble.put(label(reference, 14, colors.secondary)
        .single()
        .apply {
          setOnClickListener { presenter.revealMessage(id) }
        })
    }
    val content = content(item, state)
    bubble.put(content, WRAP_CONTENT, gap = 2)
    val tag = bubble.put(row(), gap = 4)
    tag.gravity = Gravity.END or Gravity.CENTER_VERTICAL
    if (item.edited) {
      tag.put(label(caption(R.string.message_edited), 12, colors.secondary))
    }
    tag.put(label(item.createdAt.formatMessageTime(), 12, colors.onSurfaceVariant), gap = if (item.edited) 4 else 0)
    if (item is ChatMessageItem.Local) {
      if (MessageSendState.FAILED == item.sendState) {
        tag.put(action(caption(R.string.chat_send_retry)) { presenter.retryMessage(item.data.clientMessageId) })
      } else if (MessageSendState.SENDING == item.sendState) {
        tag.put(label(caption(R.string.chat_send_state_sending), 12, colors.secondary), gap = 4)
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
        val chips = items()
          .apply {
            this.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(host, androidx.recyclerview.widget.RecyclerView.HORIZONTAL, false)
          }
        chips.showRows(counts.map { reaction ->
          val emoji = reaction.emoji
          val active = emoji in remote.data.reactions?.selectedEmojisList.orEmpty()
          ListRow(emoji, reaction to active) {
            label(getString(R.string.reaction_count, emoji, reaction.count), 14, colors.primary)
              .apply {
                press(if (active) colors.tertiaryContainer else colors.surfaceVariant) { reactions.toggle(remote.data, emoji) }
                pad(8, 6)
                setOnLongClickListener {
                  reactions.details(remote.data, emoji)
                  true
                }
              }
          }
        })
        bubble.put(chips, height = 36.dpi, gap = 4)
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
      return@with label(caption(R.string.message_recalled), 14, colors.secondary)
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
      is MessageContent.Stream   -> column()
        .apply {
          if (body.accumulatedText.isNotEmpty()) {
            put(if (streamContentUsesMarkdown(body.contentType)) formatted(body.accumulatedText) else label(body.accumulatedText))
          }
          if (MessageStreamPhase.ERROR == body.phase) {
            put(label(body.errorMessage?.ifBlank { null } ?: getString(R.string.message_stream_interrupted), 14, colors.error))
          } else if (!body.phase.isTerminal) {
            put(label(caption(R.string.message_stream_generating), 14, colors.primary))
          }
        }
      is MessageContent.Image    -> {
        val source = url(body.fileId)
        ImageView(host)
          .apply {
            this.minimumWidth = 202.dpi
            this.minimumHeight = (202 * body.height.coerceAtLeast(1) / body.width.coerceAtLeast(1)).dpi.coerceIn(90.dpi, 290.dpi)
            this.maxHeight = 290.dpi
            this.adjustViewBounds = true
            this.contentDescription = getString(R.string.conversations_preview_image)
            this.tag = item.stableId
            if (null != source) {
              Glide.with(this)
                .load(source)
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .disallowHardwareConfig()
                .fitCenter()
                .into(object : DrawableImageViewTarget(this) {
                  override fun onLoadFailed(errorDrawable: Drawable?) {
                    super.onLoadFailed(errorDrawable)
                    presenter.resolveMediaURL(body.fileId)
                  }
                })
                .clearOnDetach()
            }
            setOnClickListener { media.show(it, false) { presenter.localMedia(body.fileId) } }
          }
      }
      is MessageContent.Audio    -> column()
        .apply {
          put(action(getString(R.string.media_duration, getString(R.string.voice_message), body.durationMs / 1000)) {
            media.show(null, true) { presenter.localMedia(body.fileId) }
          })
          body.transcript?.let { put(label(it, 14)) }
        }
      is MessageContent.Video    -> column()
        .apply {
          val poster = put(ImageView(host)
            .apply {
              this.tag = item.stableId
              this.scaleType = ImageView.ScaleType.CENTER_CROP
              this.contentDescription = getString(R.string.conversations_preview_video)
              this.background = box(colors.surfaceVariant)
              if (body.thumbnailFileId.isNotBlank()) {
                url(body.thumbnailFileId)
                  ?.let { thumbnail ->
                    Glide.with(this)
                      .load(thumbnail)
                      .diskCacheStrategy(DiskCacheStrategy.NONE)
                      .disallowHardwareConfig()
                      .centerCrop()
                      .into(this)
                      .clearOnDetach()
                  }
              } else {
                this.scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(symbol(Glyph.PLAY))
              }
            }, 206.dpi, 126.dpi)
          fun preview() {
            media.show(poster, true) { presenter.localMedia(body.fileId) }
          }
          poster.setOnClickListener { preview() }
          put(action(getString(R.string.media_duration, getString(R.string.conversations_preview_video), body.durationMs / 1000), click = ::preview))
        }
      is MessageContent.File     -> action(getString(R.string.details_pair, body.name, android.text.format.Formatter.formatFileSize(host, body.size))) { save(body) }
      is MessageContent.Card     -> {
        val model = cards.get(item.stableId)
          ?.takeIf { it.source == body.json } ?: CardModel(body.json)
            .also { cards.put(item.stableId, it) }
        val message = (item as? ChatMessageItem.Remote)?.data?.messageId
        model.view(host, body.fallbackText, ::url, media::play, mini) { verb, data ->
          message?.let { presenter.submitCardAction(it, verb, data) }
        }
      }
      MessageContent.Recalled    -> label(caption(R.string.message_recalled))
      else                       -> label(caption(R.string.message_unsupported))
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
      event.memberIds.firstOrNull()
        ?.let(::name)
        .orEmpty()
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

private fun Long.formatMessageTime(): String {
  if (0L >= this) {
    return ""
  }
  return SimpleDateFormat("HH:mm", Locale.getDefault())
    .format(Date(this))
}
