package io.github.kerynex.android.modules.chat

import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import io.github.kerynex.android.modules.chat.recording.RecordingDraft
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.ktv.dpf
import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import io.github.kerynex.android.modules.profile.UserProfileActivity
import io.github.kerynex.android.modules.search.SearchActivity
import io.github.kerynex.android.modules.search.SearchContent
import android.widget.*
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.FileProvider
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.RecyclerView
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal class ChatActivity(
  private val conversationID: String,
  private var explicit: Long,
  private val initialTitle: String? = null,
  private val initialAvatarURL: String? = null,
  private val threadRoot: Long? = null
) : BaseActivity(Routes.chatRoute(conversationID, threadRoot = threadRoot)) {
  override val rowTransitionTint: Int get() = host.colors.primary
  private val presenter by lazy { own(providers.chat.create(conversationID, threadRoot)) }
  private val reactions by lazy { own(providers.reactions.get()) }
  private val recorder by lazy { VoiceRecorder(host.applicationContext) }
  private lateinit var history: ChatHistory
  private lateinit var keyboard: ChatKeyboard
  private lateinit var input: EditText
  private lateinit var send: View
  private lateinit var record: View
  private lateinit var attachments: View
  private lateinit var tools: View
  private lateinit var more: View
  private var moreMenu: PopupMenu? = null
  private lateinit var banner: TextView
  private lateinit var chatTitle: TextView
  private lateinit var suggestions: RecyclerView
  private val group = (conversationID.toLongOrNull() ?: 0L) in 1L..Int.MAX_VALUE.toLong()
  private var composer: ChatComposer? = null
  private val voicePlayback = VoicePlayback(lifetime, { presenter.localMedia(it) }) {
    if (group) {
      !recorder.isRecording
    } else {
      composer?.prepareVoicePlayback() ?: false
    }
  }
  private lateinit var face: FrameLayout
  private var faceName: String? = null
  private var faceURL: String? = null
  private var profile: ContactData? = null
  private var entities = emptyList<TextEntityData>()
  private var before = ""
  private var syncedVersion = 0L
  private var draftReady = false
  private var changed = false
  private var reply: ChatMessageItem.Remote? = null
  private var editing: ChatMessageItem.Remote? = null
  private var savedInput: Pair<TextFieldValue, List<TextEntityData>>? = null
  private var allowMedia = false
  private var details: AlertDialog? = null
  private var voiceDialog: AlertDialog? = null
  private var mentionOpen = false
  private var reactionList: RecyclerListView? = null
  private val leaveGroup = Runnable {
    if (lifetime.isActive && isCurrentPage() && presenter.groupExited.value) {
      back()
    }
  }

  override fun onCreateView(): View = with(host) {
    val page = column()
      .apply { this.setBackgroundColor(colors.surfaceVariant) }
    val heading = navigationRow(elevated = false)
      .apply {
        this.putBack(action = ::back)
        if (!group) {
          this@ChatActivity.face = this.put(FrameLayout(host), 40.dpi, 40.dpi)
            .apply {
              this.contentDescription = getString(R.string.user_profile_title)
              this.setTag(R.id.localized_description, R.string.user_profile_title)
              this.press(radius = 20) { showProfile() }
            }
        }
        this@ChatActivity.chatTitle = this.grow(label(caption(R.string.chat_title), 20, bold = true)
          .single()
          .apply {
            this.minHeight = 48.dpi
            this.gravity = Gravity.CENTER_VERTICAL
            this.pad(if (group) 0 else 10, 0)
            this.setOnClickListener {
              if (group) {
                conversationID.toIntOrNull()
                  ?.let { open(Routes.groupDetailRoute(it)) }
              } else {
                showProfile()
              }
            }
          })
        this@ChatActivity.tools = this.put(iconButton(Glyph.DISCOVER, R.string.chat_agent_tools) { showTools() })
        this@ChatActivity.more = this.put(iconButton(Glyph.MORE, R.string.chat_more_actions, ::showMore))
      }
    more.isVisible = threadRoot == null
    val selectionBar = ChatSelectionBar(host, presenter::dismissSelection, ::confirmSelection) {
      safety.forward(conversationID.toLong(), presenter.selection.value.ids.toList(), presenter::dismissSelection)
    }
    // Both modes share one outline. A shadow drawn inside this frame would be clipped.
    page.put(FrameLayout(host)
      .actionBarSurface()
      .apply {
        this.addView(heading, MATCH_PARENT, WRAP_CONTENT)
        this.addView(selectionBar.root, MATCH_PARENT, MATCH_PARENT)
      })
    val status = page.put(label(caption(R.string.chat_load_failed), 14, colors.primary)
      .center()
      .apply {
        this.isVisible = false
        this.pad(10, 6)
        this.setOnClickListener { presenter.retryLoad() }
      })
    val body = page.grow(FrameLayout(host))
    val list = items()
    body.addView(list, MATCH_PARENT, MATCH_PARENT)
    val latest = iconButton(Glyph.DOWN, R.string.chat_scroll_to_latest) {}
    latest.run {
      isVisible = false
      background = box(colors.surface, 32)
      elevation = 4.dpf
    }
    body.addView(latest, FrameLayout.LayoutParams(48.dpi, 48.dpi, Gravity.END or Gravity.BOTTOM)
      .apply {
        this.marginEnd = 16.dpi
        this.bottomMargin = 14.dpi
      })
    // The history itself is transparent until its first reading position has been laid out.
    val loading = loadingIndicator()
      .apply { this.isVisible = false }
    body.addView(loading, FrameLayout.LayoutParams(48.dpi, 48.dpi, Gravity.CENTER))
    val media = MediaViewer(list) { presentActivity(it) }
    val bubbles = MessageBubbles(host, lifetime, presenter, reactions, media, voicePlayback, ::actions, ::export, ::mini, ::showSenderProfile, ::openThread) { id ->
      safety.source(conversationID.toLong(), id) { presenter.revealMessage(it.messageId) }
    }
    bubbles.showReaders = { id -> showReaders(id, 0) }
    watch(presenter.signals.receipts, bubbles::applyReceipts)
    watch(presenter.signals.typing) { renderTitle(presenter.uiState.value.header) }
    history = ChatHistory(list, presenter, latest, loading, bubbles, lifetime) { blink ->
      if (isCurrentPage() && !deferUntilTransitionEnds(blink)) {
        blink()
      }
    }
    watch(presenter.removals) { event ->
      if (event.conversation == conversationID.toLong() && event.owner == presenter.uiState.value.currentUserId) {
        history.remove(event.ids)
      }
    }
    list.post {
      if (list.isAttachedToWindow && !deferUntilTransitionEnds(history::showLoading)) {
        history.showLoading()
      }
    }
    val controls = page.put(column())
    suggestions = controls.put(items(), height = 140.dpi)
    banner = controls.put(label("", 14, colors.primary)
      .single()
      .apply {
        this.isVisible = false
        this.pad(16, 10)
        this.setOnClickListener { resetMode() }
      })
    val emoji: ImageButton
    if (group) {
      emoji = iconButton(Glyph.EMOJI, R.string.chat_emoji) {}
      controls.put(row()
        .apply {
          this.pad(4, 6)
          this@ChatActivity.attachments = this.put(iconButton(Glyph.ADD, R.string.chat_add_attachment) { attachMedia() })
          this.put(emoji)
          this@ChatActivity.input = this.grow(field(R.string.chat_placeholder)
            .apply {
              this.isSingleLine = false
              this.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
              this.maxLines = 5
              this.minHeight = 56.dpi
              this.setPadding(12.dpi, 18.dpi, 12.dpi, 8.dpi)
            })
          this@ChatActivity.record = this.put(iconButton(Glyph.MIC, R.string.voice_record) { voice() })
          this@ChatActivity.send = this.put(iconButton(Glyph.SEND, R.string.chat_send) { submit() })
            .apply {
              this.background = box(colors.primary, 28)
              this.setImageDrawable(symbol(Glyph.SEND, colors.onPrimary))
            }
        })
    } else {
      val privateBar = ChatComposer(
        host, media, voicePlayback::stop,
        { permission, reply -> host.prompt(this@ChatActivity, permission, reply) },
        {
          keyboard.close()
          attachMedia()
        },
        ::submit,
        ::submitRecording
      )
      composer = privateBar
      input = privateBar.input
      emoji = privateBar.emoji
      controls.put(privateBar.root)
    }
    (input as AppCompatEditText)
      .attachEmoji()
    keyboard = ChatKeyboard(input, page.put(FrameLayout(host), height = 0), emoji) { emojiText ->
      val updated = insertTextAtSelection(value(), emojiText)
      replace(updated, adjustTextEntities(before, updated.text, entities))
    }
    composer?.closeKeyboard = { keyboard.close() }
    input.doAfterTextChanged {
      val text = it.toString()
      entities = adjustTextEntities(before, text, entities)
      before = text
      if (text.isBlank()) presenter.signals.edit(false)
      else if (draftReady && input.hasFocus() && isCurrentPage()) presenter.signals.edit(true)
      changed = true
      refreshInput()
    }
    refreshComposer()
    watch(presenter.render.header, ::renderTitle)
    watch(presenter.render.tools) { tools.isVisible = it }
    watch(presenter.render.status) { state ->
      status.isVisible = ChatStatus.HISTORY_ERROR == state
      if (ChatStatus.EMPTY_ERROR == state) {
        list.emptyState(R.drawable.ic_ms_chat_bubble, R.string.chat_load_failed, R.string.chat_load_failed_desc, action = presenter::retryLoad)
      } else {
        list.emptyState(R.drawable.ic_ms_chat_bubble, R.string.chat_empty, R.string.chat_empty_desc)
      }
    }
    watch(presenter.render.history) { state ->
      history.render(state)
      val target = (reply ?: editing)?.data?.messageId
      if (target != null) {
        val current = state.activeTarget(target)
        if (current == null) {
          resetMode()
        } else if (reply != null) {
          showReply(current, state)
        }
      }
    }
    watch(presenter.selection) { state ->
      if (state.active != selectionBar.root.isVisible) {
        if (state.active) {
          keyboard.stop()
          voicePlayback.stop()
        } else {
          keyboard.start()
        }
        controls.isVisible = !state.active
        heading.visibility = if (state.active) View.INVISIBLE else View.VISIBLE
      }
      selectionBar.render(state)
      history.showSelection(state)
    }
    watch(presenter.selectionNotices) { notice(it) }
    watch(presenter.render.suggestions, ::suggest)
    watch(presenter.mentionedUsers, ::showMentionedUser)
    watch(reactions.detailsState, ::renderReactions)
    watch(reactions.failures) { notice(getString(R.string.reactions_failed)) }
    val mediaEnabled = client.get().features
      .map { it?.media ?: false }
      .distinctUntilChanged()
    watch(mediaEnabled) {
      allowMedia = it
      refreshComposer()
    }
    watch(presenter.groupExited) { exited ->
      if (exited) {
        presenter.remember(null)
        input.post(leaveGroup)
      }
    }
    lifetime.launch {
      history.start(explicit)
      explicit = 0
    }
    lifetime.launch {
      val (text, spans) = presenter.draft()
      if (!changed && text.isNotEmpty()) {
        replace(TextFieldValue(text, TextRange(text.length)), spans)
      }
      draftReady = true
    }
    val overlay = composer?.layers ?: return@with page
    FrameLayout(host)
      .apply {
        this.addView(page, MATCH_PARENT, MATCH_PARENT)
        this.addView(overlay, MATCH_PARENT, MATCH_PARENT)
      }
  }

  private fun showSenderProfile(sender: SenderStamp, face: View) {
    if (!isCurrentPage() || !face.isAttachedToWindow || sender.anchor != face.tag) {
      return
    }
    keyboard.close()
    val page = UserProfileActivity(sender.anchor.user, sender.name, sender.avatarURL, updated = presenter::updateSender)
    page.originReady = history::senderReady
    page.origin = { history.senderAvatar(sender.anchor) }
    presentActivity(page, face)
  }

  private fun showMore() {
    if (null != moreMenu || !isCurrentPage()) {
      return
    }
    val popup = PopupMenu(host, more)
    moreMenu = popup
    popup.setForceShowIcon(true)
    popup.menu.add(R.string.chat_search)
      .setIcon(host.symbol(Glyph.SEARCH))
      .setOnMenuItemClickListener {
        if (isCurrentPage() && !(composer?.recording ?: false) && !(group && recorder.isRecording)) {
          presentActivity(searchPage())
        }
        true
      }
    popup.menu.add(R.string.history_clear)
      .setIcon(host.symbol(Glyph.DELETE))
      .setOnMenuItemClickListener {
        confirmClearHistory()
        true
      }
    popup.menu.add(R.string.flow_organize).setOnMenuItemClickListener {
      val peer = presenter.uiState.value.conversationPeerId
      safety.organize(conversationID.toLong(), if (group) peer else 0, if (group) 0 else peer)
      true
    }
    if (editing == null && draftReady) popup.menu.add(R.string.flow_draft).setOnMenuItemClickListener {
      val original = input.text.toString()
      safety.draft(conversationID.toLong(), threadRoot ?: 0, original, history.readingAnchor(), { text, version ->
        if (isCurrentPage() && input.text.toString() == original) {
          syncedVersion = version
          if (text != original) {
            replace(TextFieldValue(text, TextRange(text.length)), emptyList())
            presenter.saveDraft(text)
          }
        }
      }, { presenter.revealMessage(it) })
      true
    }
    popup.setOnDismissListener { moreMenu = null }
    popup.show()
  }

  private fun confirmClearHistory() {
    lifetime.launch {
      val boundary = try {
        presenter.historyBoundary()
      } catch (x: Throwable) {
        ensureActive()
        if (isCurrentPage()) {
          host.notice(host.getString(R.string.request_error))
        }
        return@launch
      }
      if (!isCurrentPage()) {
        return@launch
      }
      if (0L >= boundary) {
        host.notice(host.getString(R.string.history_nothing))
        return@launch
      }
      confirm(R.string.history_clear, host.getString(R.string.history_clear_note)) {
        if (isCurrentPage()) {
          lifetime.launch {
            val result = presenter.clearHistory(boundary)
            if (isCurrentPage() && null != result) {
              if (R.string.history_cleared == result) {
                resetMode()
              }
              host.notice(host.getString(result))
            }
          }
        }
      }
    }
  }

  private fun showProfile() {
    val userId = presenter.uiState.value.conversationPeerId
    if (0 >= userId || (composer?.recording ?: false)) {
      return
    }
    keyboard.close()
    val page = UserProfileActivity(userId, chatTitle.text.toString(), faceURL) { user ->
      profile = user
      renderTitle(presenter.uiState.value.header)
    }
    page.origin = { face }
    presentActivity(page)
  }

  private fun renderTitle(state: ChatHeader) = with(host) {
    val peer = state.peerId
    val user = profile?.takeIf { it.userId == peer }
    val title = user?.displayName() ?: state.title.ifBlank {
      initialTitle ?: state.senderName ?: when {
        group    -> getString(R.string.chat_group_fallback, conversationID)
        0 < peer -> getString(R.string.chat_user_fallback, peer)
        else     -> getString(R.string.chat_conversation_fallback, conversationID)
      }
    }
    val people = presenter.signals.typing.value
    chatTitle.emoji(when {
      people.isNotEmpty() -> getString(R.string.chat_typing, people.take(2).joinToString(", ") + if (people.size > 2) " +${people.size - 2}" else "")
      threadRoot == null -> title
      else -> getString(R.string.chat_thread_title, title)
    })
    chatTitle.contentDescription = if (group) getString(R.string.chat_group_details_hint) else title
    if (!group) {
      val url = user?.avatarURL ?: state.avatarURL ?: initialAvatarURL
      if (url != faceURL || title != faceName && url.isNullOrBlank()) {
        faceName = title
        faceURL = url
        face.removeAllViews()
        face.addView(avatar(title, url, 40), MATCH_PARENT, MATCH_PARENT)
      }
    }
  }

  private fun showReaders(id: Long, after: Int) {
    lifetime.launch {
      val page = runCatching { presenter.signals.readers(id, after) }.getOrNull()
      if (!isCurrentPage()) return@launch
      if (page == null) {
        host.notice(host.getString(R.string.request_error))
        return@launch
      }
      val dialog = AlertDialog.Builder(host).setTitle(R.string.chat_read_by)
        .setMessage(page.names.joinToString("\n")).setNegativeButton(android.R.string.ok, null)
      if (page.next > 0) dialog.setPositiveButton(R.string.chat_more_readers) { _, _ -> showReaders(id, page.next) }
      show(dialog)
    }
  }

  private fun showMentionedUser(user: ContactData) {
    show(
      AlertDialog.Builder(host)
        .setTitle(user.displayName())
        .setMessage(user.username)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.profile_message) { _, _ -> contact(user.userId) }
    )
  }

  private fun refreshInput() {
    refreshComposer()
    suggest(presenter.uiState.value.suggestions)
  }

  private fun refreshComposer() {
    if (group) {
      send.isVisible = input.text.isNotBlank()
      attachments.isVisible = allowMedia && null == editing
      record.isVisible = attachments.isVisible && !send.isVisible
    } else {
      composer?.refresh(allowMedia, null != editing)
    }
  }

  private fun value(): TextFieldValue {
    val start = input.selectionStart.coerceIn(0, input.length())
    val end = input.selectionEnd.coerceIn(0, input.length())
    return TextFieldValue(input.text.toString(), TextRange(start, end))
  }

  private fun replace(value: TextFieldValue, spans: List<TextEntityData>) {
    input.setText(value.text)
    input.setSelection(value.selection.start, value.selection.end)
    entities = spans
    refreshInput()
  }

  private fun suggest(state: ChatSuggestions) = with(host) {
    val value = value()
    val mention = mentionQuery(value)
      ?.takeIf { state.isGroupConversation }
    val command = commandQuery(value)
    val rows = mutableListOf<ListRow>()
    if (null != mention) {
      if (!mentionOpen) {
        mentionOpen = true
        presenter.loadMentionCandidates()
      }
      state.mentionCandidates.filter { it.name.contains(mention.filter, true) }
        .forEach { user ->
          rows.add(ListRow(user.userId.toString(), user) {
            entry(if (user.userId > 0) user.name + " #" + user.userId else user.name) {
              val (next, spans) = insertMention(value(), entities, user)
              replace(next, spans)
            }
          })
        }
      if (state.mentionsLoadFailed) {
        rows.add(ListRow("retry", Unit) { action(caption(R.string.chat_mention_retry), click = presenter::loadMentionCandidates) })
      }
    } else {
      mentionOpen = false
    }
    if (null != command && state.commands.isNotEmpty()) {
      filteredAgentCommands(state.commands, command)
        .forEach { item ->
          rows.add(ListRow(item.command, item) { entry(item.command, item.description) { insertCommand(item.command) } })
        }
    }
    suggestions.isVisible = rows.isNotEmpty()
    suggestions.showRows(rows)
  }

  private fun showTools() = with(host) {
    val agent = presenter.uiState.value.agentInfo
    if (null == agent) {
      presenter.loadAgentTools()
      return@with
    }
    choose(R.string.chat_agent_tools, buildList {
      if (agent.miniAppEnabled) {
        add(getString(R.string.chat_open_mini_app) to { mini(agent.userId, "") })
      }
      filteredAgentCommands(agent.commands, "")
        .forEach { command ->
          add((command.command + "  " + command.description) to { insertCommand(command.command) })
        }
    })
  }

  private fun insertCommand(command: String) {
    val updated = insertAgentCommand(value(), command)
    replace(updated, adjustTextEntities(before, updated.text, entities))
  }

  private fun mini(agent: Int, start: String) {
    val state = presenter.uiState.value
    val info = state.agentInfo
    host.miniApp(if (0 < agent) agent else state.conversationPeerId, info?.nickname ?: state.conversationTitle,
      if (agent == info?.userId || 0 == agent) info?.miniAppPermissions ?: 0 else 0, conversationID.toLong(), start)
  }

  private fun submit() {
    val text = input.text.toString()
    if (text.isBlank()) {
      return
    }
    val edit = editing
    if (null != edit) {
      presenter.editMessage(edit.data.messageId, text, entities)
    } else {
      if (!presenter.canReplyTo(reply?.data?.messageId)) {
        Toast.makeText(host, R.string.chat_thread_choose, Toast.LENGTH_SHORT).show()
        return
      }
      history.sent()
      presenter.sendMessage(text, reply?.data?.messageId, entities)
      replace(TextFieldValue(), emptyList())
      presenter.saveDraft("")
      if (syncedVersion > 0) {
        presenter.clearSyncedDraft(syncedVersion)
        syncedVersion = 0
      }
    }
    resetMode()
    presenter.signals.edit(false)
  }

  private fun resetMode() {
    banner.isVisible = false
    reply = null
    editing = null
    savedInput?.let { replace(it.first, it.second) }
    savedInput = null
    refreshInput()
  }

  private fun confirmSelection() {
    val ids = presenter.selection.value.ids
    if (ids.isEmpty()) {
      return
    }
    confirm(R.string.chat_delete_selection_title, host.getString(R.string.chat_delete_selection_message, ids.size)) {
      presenter.deleteSelected(ids)
    }
  }

  private fun openThread(item: ChatMessageItem.Remote) {
    val message = item.data
    val root = message.threadRootId ?: message.messageId
    presentActivity(ChatActivity(conversationID, message.messageId, chatTitle.text.toString(), threadRoot = root))
  }

  private fun showReply(item: ChatMessageItem.Remote, state: ChatUiState) = with(host) {
    reply = item
    val name = state.senderNames[item.senderId]?.takeIf { it.isNotBlank() }
      ?: getString(R.string.chat_user_fallback, item.senderId)
    val preview = io.github.kerynex.android.modules.conversations.localizedMessage(host, item.content.previewText())
    banner.emoji(getString(R.string.chat_reply_summary, getString(R.string.chat_replying_to, name), preview))
    banner.isVisible = true
  }

  private fun actions(item: ChatMessageItem.Remote) = with(host) {
    val state = presenter.uiState.value
    val policy = ChatMessageActionPolicy.forMessage(item, state.currentUserId, state.pendingMessageActionId)
    val message = item.data
    val key = message.messageId
    val options = mutableListOf<Pair<String, () -> Unit>>()
    fun add(label: Int, action: () -> Unit) {
      options.add(getString(label) to action)
    }
    if (!message.recalled && message.senderId > 0 && key > 0) {
      add(R.string.flow_forward) { safety.forward(conversationID.toLong(), listOf(key)) {} }
      add(R.string.flow_saved) { safety.mark(conversationID.toLong(), key, "saved") }
      add(R.string.flow_pin) { safety.mark(conversationID.toLong(), key, "pin") }
      add(R.string.flow_later) { safety.mark(conversationID.toLong(), key, "later") }
      if (message.senderId == state.currentUserId) {
        add(R.string.safety_share) { safety.share(message) }
        add(R.string.task_title) { safety.tasks(message) }
      } else {
        add(R.string.safety_report) { safety.report(message) }
      }
    }
    if (policy.canCopy) {
      add(R.string.chat_action_copy) {
        getSystemService(ClipboardManager::class.java)
          .setPrimaryClip(ClipData.newPlainText(null, policy.copyText))
      }
    }
    if (threadRoot == null && (message.threadRootId != null || message.replyToMessageId == null)) {
      add(R.string.chat_open_thread) { openThread(item) }
    }
    if (policy.canReply) {
      add(R.string.chat_action_reply) {
        val latest = presenter.uiState.value
        val current = latest.activeTarget(key) ?: return@add
        resetMode()
        showReply(current, latest)
        input.requestFocus()
      }
    }
    if (policy.canEdit) {
      add(R.string.chat_action_edit) {
        resetMode()
        savedInput = value() to entities
        editing = item
        val text = item.content as MessageContent.Text
        replace(TextFieldValue(text.text, TextRange(text.text.length)), text.entities)
        banner.text = getString(R.string.chat_edit_summary, getString(R.string.chat_editing_message, key))
        banner.isVisible = true
      }
    }
    val config = reactions.state.value.config
    if (config.enabled && !item.recalled) {
      add(R.string.reactions_title) {
        val choices = config.emojisList.map { emoji -> emoji to { reactions.toggle(message, emoji) } }
        choose(R.string.reactions_title, choices, renderEmoji = true)
      }
    }
    if (policy.canRecall) {
      add(R.string.chat_action_recall) {
        confirm(R.string.chat_recall_confirm_title, getString(R.string.chat_recall_confirm_message)) { presenter.recallMessage(key) }
      }
    }
    if (policy.canDelete) {
      if (null == state.pendingMessageActionId && !presenter.selection.value.deleting && !(composer?.recording ?: false)) {
        add(R.string.chat_action_select) { presenter.toggleSelection(key) }
      }
      add(R.string.chat_action_delete) {
        confirm(R.string.chat_delete_confirm_title, getString(R.string.chat_delete_confirm_message)) { presenter.deleteMessage(key) }
      }
    }
    choose(R.string.chat_title, options)
  }

  private fun renderReactions(state: ReactionsUiState) = with(host) {
    val detail = state.details ?: return@with
    val list = reactionList ?: items()
      .also {
        // A dialog measures its list from the rows. Leave room for the overlay before any arrive.
        it.minimumHeight = 160.dpi
        reactionList = it
        details = show(
          AlertDialog.Builder(host)
            .setCustomTitle(label(detail.second, 24, renderEmoji = true)
              .apply { this.pad(24, 16) })
            .setView(it)
            .setPositiveButton(android.R.string.ok, null)
        )
        details?.setOnDismissListener {
          reactionList = null
          reactions.dismiss()
        }
      }
    if (state.users.isEmpty() && !state.loading) {
      if (state.loadFailed) {
        list.emptyState(R.drawable.ic_ms_person, R.string.request_error, R.string.retry, action = reactions::loadMore)
      } else {
        list.emptyState(R.drawable.ic_ms_person, R.string.reactions_empty)
      }
    }
    list.showLoading(state.loading && state.users.isEmpty())
    list.showRows(buildList {
      state.users.forEach { user ->
        add(ListRow(user.userId.toString(), user) { entry(user.nickname, user.username, renderEmoji = true) })
      }
      if (state.hasMore && isNotEmpty()) {
        add(ListRow("more", state.loading to state.loadFailed) {
          if (state.loading) {
            loadingIndicator()
          } else {
            val title = if (state.loadFailed) R.string.conversations_load_more_retry else R.string.conversations_load_more
            action(caption(title), click = reactions::loadMore)
          }
        })
      }
    })
  }

  internal fun searchPage() = SearchActivity(
    route = Routes.chatSearchRoute(conversationID),
    hint = R.string.chat_search,
    clearDescription = R.string.chat_clear_search,
    withBack = true
  ) { scope ->
    // Restored chat pages are attached before the search view binds its callbacks.
    val chat = this@ChatActivity
    val controller = ChatSearchController(scope, search = chat.presenter::searchMessages)
    val results = ChatSearchResults(chat.host, controller) { message ->
      finishSearch { chat.revealSearchResult(message) }
    }
    observe(controller.state, results::render)
    observe(chat.presenter.groupExited) { exited ->
      if (exited) {
        results.root.post { finishSearch() }
      }
    }
    SearchContent(results.root, controller::setQuery, results.root::setKeyboardInset, controller::close)
  }

  private fun revealSearchResult(message: Long) {
    if (isCurrentPage() && lifetime.isActive && !presenter.groupExited.value && 0L < message) {
      history.revealSelected(message)
    }
  }

  private suspend fun submitRecording(recording: RecordingDraft): Boolean {
    history.sent()
    val target = reply
    val sent = presenter.sendRecording(recording, host.storage, target?.data?.messageId)
    // Keep the reply attached to a failed recording draft. A later reply must survive this upload.
    currentCoroutineContext()
      .ensureActive()
    if (sent && null != target && target === reply) {
      resetMode()
    }
    return sent
  }

  private fun beginAttachment(): Long? {
    history.sent()
    val messageId = reply?.data?.messageId ?: return null
    resetMode()
    return messageId
  }

  private fun voice() = with(host) {
    prompt(this@ChatActivity, Manifest.permission.RECORD_AUDIO) { allowed ->
      if (!allowed) {
        notice(getString(R.string.voice_permission_denied))
        return@prompt
      }
      try {
        voicePlayback.stop()
        recorder.start()
        voiceDialog = show(
          AlertDialog.Builder(host)
            .setTitle(R.string.voice_recording)
            .setNegativeButton(R.string.voice_cancel, null)
            .setPositiveButton(R.string.voice_send) { _, _ ->
              runCatching { recorder.stop() }
                .onSuccess {
                  presenter.sendVoiceRecording(it, beginAttachment())
                }
                .onFailure { notice(host.getString(R.string.request_error)) }
            }
        )
          .also { it.setOnDismissListener { recorder.cancel() } }
      } catch (x: Throwable) {
        recorder.cancel()
        notice(host.getString(R.string.request_error))
      }
    }
  }

  private fun attachMedia() = with(host) {
    choose(R.string.chat_add_attachment, listOf(
      getString(R.string.media_gallery) to {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
          .setType("*/*")
          .addCategory(Intent.CATEGORY_OPENABLE)
          .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
        launch(this@ChatActivity, intent) { response ->
          response?.data?.let {
            presenter.sendVisualMedia(it, beginAttachment())
          }
        }
      },
      getString(R.string.media_file) to {
        launch(this@ChatActivity, Intent(Intent.ACTION_OPEN_DOCUMENT)
          .setType("*/*")
          .addCategory(Intent.CATEGORY_OPENABLE)) {
          it?.data?.let { uri ->
            presenter.sendFile(uri, beginAttachment())
          }
        }
      },
      getString(R.string.media_camera) to {
        prompt(this@ChatActivity, Manifest.permission.CAMERA) { granted ->
          if (granted) {
            val directory = File(cacheDir, "camera")
              .also { it.mkdirs() }
            val file = File.createTempFile("shot", ".jpg", directory)
            val uri = FileProvider.getUriForFile(host, "$packageName.fileprovider", file)
            launch(this@ChatActivity, Intent(MediaStore.ACTION_IMAGE_CAPTURE)
              .putExtra(MediaStore.EXTRA_OUTPUT, uri)
              .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)) {
              if (null != it) {
                presenter.sendVisualMedia(uri, beginAttachment())
              } else {
                file.delete()
              }
            }
          }
        }
      }
    ))
  }

  private fun export(file: MessageContent.File) = with(host) {
    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
      .setType(file.mimeType.ifBlank { "application/octet-stream" })
      .addCategory(Intent.CATEGORY_OPENABLE)
      .putExtra(Intent.EXTRA_TITLE, file.name)
    launch(this@ChatActivity, intent) { response ->
      val uri = response?.data ?: return@launch
      lifetime.launch {
        val message = try {
          withContext(Dispatchers.IO) { presenter.saveAttachment(file.fileId, file.size, uri) }
          R.string.attachment_saved
        } catch (x: Throwable) {
          ensureActive()
          (x as? AttachmentSaveFailure)?.messageId ?: R.string.attachment_save_failed
        }
        notice(getString(message))
      }
    }
  }

  // Pre-Android 11 needs resize for IME insets, but ChatKeyboard already reserves the tray height.
  override val resizeForKeyboard get() = Build.VERSION_CODES.R > Build.VERSION.SDK_INT
  override fun insets(value: WindowInsetsCompat, bars: Int, keyboard: Int): Int = bars

  override fun interceptBack(): Boolean {
    if (presenter.selection.value.active) {
      presenter.dismissSelection()
      return true
    }
    if (composer?.consumeBack() ?: false) {
      return true
    }
    return keyboard.close()
  }

  override fun onStart() {
    presenter.visible()
    composer?.start()
    if (!presenter.selection.value.active) {
      keyboard.start()
    }
    super.onStart()
  }

  override fun onStop() {
    history.stopBursts()
    input.removeCallbacks(leaveGroup)
    voicePlayback.stop()
    if (!presenter.groupExited.value) {
      history.save()
    }
    if (draftReady && changed) {
      presenter.saveDraft(savedInput?.first?.text ?: input.text.toString(), savedInput?.second ?: entities)
    }
    moreMenu?.dismiss()
    voiceDialog?.dismiss()
    voiceDialog = null
    composer?.stop()
    keyboard.stop()
    if (group && recorder.isRecording) {
      recorder.cancel()
    }
    presenter.hidden()
    super.onStop()
  }

  override fun onDestroy() {
    voicePlayback.stop()
    composer?.destroy()
    history.destroy()
    super.onDestroy()
  }
}
