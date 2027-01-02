package io.github.kerynex.android.modules.chat

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.SystemClock
import android.text.Spannable
import android.text.SpannableString
import android.text.method.LinkMovementMethod
import android.text.style.*
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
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
import kotlinx.coroutines.*

internal fun Context.sendingClock(started: Long) = ImageView(this).apply {
  contentDescription = context.getString(R.string.chat_send_state_sending)
  setTag(R.id.localized_description, R.string.chat_send_state_sending)
  setPadding(0, 2.dpi, 0, 0)
  setImageDrawable(SendingClockDrawable(started))
  setColorFilter(context.colors.onSurfaceVariant)
}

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
  return label(styled, 16, renderEmoji = true)
    .apply {
      if (used.isNotEmpty()) {
        this.movementMethod = LinkMovementMethod.getInstance()
        this.setLinkTextColor(colors.primary)
      }
    }
}

internal class MessageBubbles(
  private val host: Context,
  private val scope: CoroutineScope,
  private val presenter: ChatPresenter,
  private val reactions: ReactionsPresenter,
  private val media: MediaViewer,
  private val voicePlayback: VoicePlayback,
  private val actions: (ChatMessageItem.Remote) -> Unit,
  private val save: (MessageContent.File) -> Unit,
  private val mini: (Int, String) -> Unit,
  private val openSender: ((SenderStamp, View) -> Unit)? = null,
  private val openThread: ((ChatMessageItem.Remote) -> Unit)? = null,
  private val openSource: ((Long) -> Unit)? = null
) {
  private val markdown by lazy {
    Markwon.builder(host)
      .textSetter { view, parsed, _, complete ->
        view.emoji(parsed)
        complete.run()
      }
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
  private val indicators = java.util.WeakHashMap<TextView, Long>()
  var showReaders: ((Long) -> Unit)? = null

  fun applyReceipts(items: Map<Long, io.github.kerynex.android.client.Receipt>) {
    indicators.toMap().forEach { (view, id) -> paintReceipt(view, id, items[id]) }
  }

  internal fun paintReceipt(view: TextView, id: Long, receipt: io.github.kerynex.android.client.Receipt?) {
    val read = (receipt?.readers ?: 0) > 0
    val group = presenter.conversationId.toLong() ushr 32 == 0L
    view.text = if (group && read) host.getString(R.string.chat_read_count, receipt?.readers) else ""
    view.setCompoundDrawablesWithIntrinsicBounds(when {
      group -> 0
      read -> R.drawable.ic_chat_read
      receipt?.delivered == true -> R.drawable.ic_chat_sent
      else -> 0
    }, 0, 0, 0)
    view.compoundDrawables[0]?.mutate()?.setTint(host.colors.onSurfaceVariant)
    view.contentDescription = when {
      group && read -> view.text
      read -> host.getString(R.string.chat_read_by)
      receipt?.delivered == true -> host.getString(R.string.chat_delivered)
      else -> host.getString(R.string.chat_send_state_sent)
    }
    view.setOnClickListener(null)
    view.isClickable = false
    if (group && read) view.setOnClickListener { showReaders?.invoke(id) }
  }

  private fun indicator(id: Long): View {
    val view = host.label("", 12, host.colors.secondary)
    paintReceipt(view, id, presenter.signals.receipts.value[id])
    view.minWidth = 18.dpi
    view.minHeight = 16.dpi
    view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
      override fun onViewAttachedToWindow(v: View) {
        indicators[view] = id
        paintReceipt(view, id, presenter.signals.receipts.value[id])
        presenter.signals.rows(indicators.values.toList())
      }
      override fun onViewDetachedFromWindow(v: View) {
        indicators.remove(view)
        presenter.signals.rows(indicators.values.toList())
      }
    })
    return view
  }

  private val clocks = android.util.LruCache<String, Long>(64)

  fun key(row: ChatTimelineItem.Message, state: ChatUiState): MessageRowKey {
    val item = row.message
    val media = if (item.content is MessageContent.Card) state.mediaURLs else null
    val source = (item as? ChatMessageItem.Local)
      ?.let { state.uploadSources[it.data.clientMessageId] }
    val own = item is ChatMessageItem.Local || item.senderId == state.currentUserId
    val sender = if (!own && state.isGroupConversation && row.showSenderIdentity) {
      val name = state.senderNames[item.senderId]
        ?.takeIf { it.isNotBlank() }
        ?: host.getString(R.string.chat_user_fallback, item.senderId)
      SenderStamp(SenderAnchor(item.stableId, item.senderId), name, state.senderAvatarURLs[item.senderId])
    } else {
      null
    }
    val pending = item is ChatMessageItem.Remote && item.data.messageId == state.pendingMessageActionId
    val eventNames = if (item.content is MessageContent.GroupEvent) state.senderNames else null
    return MessageRowKey(item, listOf(media, source, pending, eventNames), own, sender, item.createdAt.takeIf { row.showTime && 0L < it })
  }

  fun create(row: ChatTimelineItem.Message, state: ChatUiState, appearance: MessageRowKey = key(row, state)): View = with(host) {
    val item = row.message
    val remote = item as? ChatMessageItem.Remote
    val event = item.content as? MessageContent.GroupEvent
    if (null != event) {
      return@with label(groupEventText(event, state.senderNames), 14, colors.onSurfaceVariant, renderEmoji = true)
        .center()
        .apply { this.pad(18, 10) }
    }
    val own = appearance.own
    val shell = MessageBubble(host)
    if (remote != null && !remote.recalled) shell.remoteId = remote.data.messageId
    val bubble = shell.body
    item.replyToMessageId?.let { id ->
      val preview = item.replyPreview
      val reference = preview?.let {
        val text = io.github.kerynex.android.modules.conversations.localizedMessage(host, it.text)
        val name = it.senderNickname.ifBlank { state.senderNames[it.senderId].orEmpty() }
        if (name.isBlank()) text else getString(R.string.details_pair, name, text)
      } ?: getString(R.string.chat_reply_reference, id)
      bubble.put(label(reference, 14, colors.secondary, renderEmoji = true)
        .single()
        .apply {
          this.setOnClickListener { openSource?.invoke(id) ?: presenter.revealMessage(id) }
        })
    }
    if (presenter.threadRoot == null && item is ChatMessageItem.Remote && item.data.threadRootId != null && openThread != null) {
      bubble.put(label(getString(R.string.chat_open_thread), 14, colors.primary, true).apply {
        this.pad(0, 4)
        this.setOnClickListener { openThread.invoke(item) }
      })
    }
    val content = content(item, state)
    if (content is TextView && (item.content is MessageContent.Text || item.content is MessageContent.Markdown)) {
      content.run {
        minWidth = 24.dpi
        minHeight = 28.dpi
        maxWidth = 440.dpi
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        if (own) {
          setTextColor(colors.onPrimaryContainer)
        }
      }
    }
    bubble.put(content, WRAP_CONTENT, gap = if (0 == bubble.childCount) 0 else 4)
    if (content is VoiceMessageView) {
      // Keep the padding tappable without exposing a second play action to TalkBack.
      shell.run {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnClickListener { content.callOnClick() }
      }
    }
    val failed = item is ChatMessageItem.Local && MessageSendState.FAILED == item.sendState
    val status = receipt(item, own && !failed)
    if (null != remote && state.pendingMessageActionId != remote.data.messageId) {
      val listener = View.OnLongClickListener {
        actions(remote)
        true
      }
      shell.setOnLongClickListener(listener)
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
            label(getString(R.string.reaction_count, emoji, reaction.count), 14, colors.primary, renderEmoji = true)
              .apply {
                this.press(if (active) colors.tertiaryContainer else colors.surfaceVariant) { reactions.toggle(remote.data, emoji) }
                this.pad(8, 6)
                this.setOnLongClickListener {
                  reactions.details(remote.data, emoji)
                  true
                }
              }
          }
        })
        bubble.put(chips, height = 36.dpi, gap = 4)
      }
    }
    shell.bind(own, status)
    val line = if (failed && item is ChatMessageItem.Local) {
      row()
        .apply {
          this.clipChildren = false
          this.put(action(caption(R.string.chat_send_retry)) { presenter.retryMessage(item.data.clientMessageId) }
            .apply { this.setTextColor(colors.error) })
          this.put(shell)
        }
    } else {
      shell
    }
    val root = column()
      .apply {
        this.clipChildren = false
        this.addView(line, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
          .apply {
            this.gravity = if (own) Gravity.END else Gravity.START
            this.topMargin = 6.dpi
            this.bottomMargin = 4.dpi
            this.marginStart = if (own) 60.dpi else 12.dpi
            this.marginEnd = if (own) 12.dpi else 60.dpi
          })
      }
    MessageFooter(root, appearance, openSender)
    root
  }

  private fun receipt(item: ChatMessageItem, showDelivery: Boolean): View? = with(host) {
    if (MessageSendState.SENDING != item.sendState) {
      clocks.remove(item.stableId)
    }
    if (!item.edited && !showDelivery) {
      return@with null
    }
    val status = row()
    if (item.edited) {
      status.put(label(caption(R.string.message_edited), 12, colors.secondary))
    }
    if (showDelivery) {
      // Resolving media metadata must not restart the sending clock.
      val started = if (MessageSendState.SENDING == item.sendState) {
        clocks.get(item.stableId) ?: SystemClock.uptimeMillis()
          .also { clocks.put(item.stableId, it) }
      } else {
        null
      }
      val view = when {
        started != null -> sendingClock(started)
        item is ChatMessageItem.Remote && !item.recalled -> indicator(item.data.messageId)
        else -> null
      }
      if (view != null) status.put(view, gap = if (item.edited) 4 else 0)
    }
    if (item.content is MessageContent.Image) {
      status.run {
        background = box(colors.surface, 12)
        pad(6, 2)
      }
    }
    status
  }

  private fun formatted(text: String): TextView {
    val view = host.label(text, renderEmoji = true)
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
    val source = (item as? ChatMessageItem.Local)
      ?.let { state.uploadSources[it.data.clientMessageId] }
    when (val body = item.content) {
      is MessageContent.Text     -> richText(body, presenter::showMentionedUser)
      is MessageContent.Markdown -> formatted(body.text)
      is MessageContent.Stream   -> column()
        .apply {
          if (body.accumulatedText.isNotEmpty()) {
            val text = body.accumulatedText
            this.put(if (streamContentUsesMarkdown(body.contentType)) formatted(text) else label(text, renderEmoji = true))
          }
          if (MessageStreamPhase.ERROR == body.phase) {
            this.put(label(body.errorMessage?.ifBlank { null } ?: getString(R.string.message_stream_interrupted), 14, colors.error))
          } else if (!body.phase.isTerminal) {
            this.put(label(caption(R.string.message_stream_generating), 14, colors.primary))
          }
        }
      is MessageContent.Image    -> MessageThumbnail(host)
        .apply {
          this.tag = item.stableId
          this.contentDescription = getString(R.string.conversations_preview_image)
          this.background = box(colors.surfaceVariant, 12)
          this.clipToOutline = true
          this.photo(body.width, body.height)
          if (null != source) {
            this.preview(source)
          } else {
            this.load(scope, presenter, body.fileId)
            this.setOnClickListener { media.show(it, false) { presenter.localMedia(body.fileId) } }
          }
        }
      is MessageContent.Audio    -> if (null != source) {
        label(getString(R.string.media_duration, getString(R.string.voice_message), body.durationMs / 1000))
      } else {
        VoiceMessageView(host).also { voicePlayback.bind(it, body) }
      }
      is MessageContent.Video    -> column()
        .apply {
          val poster = this.put(MessageThumbnail(host)
            .apply {
              this.tag = item.stableId
              this.photo(206, 126)
              this.clipToOutline = true
              this.scaleType = ImageView.ScaleType.CENTER_CROP
              this.contentDescription = getString(R.string.conversations_preview_video)
              this.background = box(colors.surfaceVariant)
              if (null != source) {
                this.preview(source)
              } else if (body.thumbnailFileId.isNotBlank()) {
                this.load(scope, presenter, body.thumbnailFileId)
              } else {
                this.scaleType = ImageView.ScaleType.CENTER
                this.setImageDrawable(symbol(Glyph.PLAY))
              }
            }, WRAP_CONTENT)
          fun preview() {
            media.show(poster, true) { presenter.localMedia(body.fileId) }
          }
          val duration = getString(R.string.media_duration, getString(R.string.conversations_preview_video), body.durationMs / 1000)
          if (null != source) {
            this.put(label(duration))
          } else {
            poster.setOnClickListener { preview() }
            this.put(action(duration, click = ::preview))
          }
        }
      is MessageContent.File     -> if (null != source) {
        label(body.name)
      } else {
        action(getString(R.string.details_pair, body.name, android.text.format.Formatter.formatFileSize(host, body.size))) { save(body) }
      }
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
