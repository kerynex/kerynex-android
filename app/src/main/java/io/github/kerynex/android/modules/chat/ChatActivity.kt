package io.github.kerynex.android.modules.chat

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
import android.widget.*
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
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
  private val initialAvatarURL: String? = null
) : BaseActivity(Routes.chatRoute(conversationID)) {
  override val rowTransitionTint: Int get() = host.colors.primary
  private val presenter by lazy { own(providers.chat.create(conversationID)) }
  private val reactions by lazy { own(providers.reactions.get()) }
  private val recorder by lazy { VoiceRecorder(host.applicationContext) }
  private val media by lazy { MediaViewer { presentActivity(it) } }
  private lateinit var history: ChatHistory
  private lateinit var keyboard: ChatKeyboard
  private lateinit var input: EditText
  private lateinit var send: View
  private lateinit var record: View
  private lateinit var attachments: View
  private lateinit var tools: View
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
  private lateinit var conversation: View
  private lateinit var searchBar: ChatSearchBar
  private lateinit var face: FrameLayout
  private var faceName: String? = null
  private var faceURL: String? = null
  private var profile: ContactData? = null
  private lateinit var results: RecyclerListView
  private var entities = emptyList<TextEntityData>()
  private var before = ""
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
    val searchIcon = iconButton(Glyph.SEARCH, R.string.chat_search) { search(true) }
    val heading = navigationRow()
      .apply {
        this.setBackgroundColor(colors.surface)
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
        this.put(searchIcon)
        this@ChatActivity.tools = this.put(iconButton(Glyph.DISCOVER, R.string.chat_agent_tools) { showTools() })
      }
    searchBar = ChatSearchBar(heading, searchIcon, presenter) { search(false) }
    page.put(searchBar.root)
    val content = page.grow(FrameLayout(host))
    val root = column()
    conversation = root
    content.addView(root, MATCH_PARENT, MATCH_PARENT)
    val status = root.put(label(caption(R.string.chat_load_failed), 14, colors.primary)
      .center()
      .apply {
        this.isVisible = false
        this.pad(10, 6)
        this.setOnClickListener { presenter.retryLoad() }
      })
    val body = root.grow(FrameLayout(host))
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
    val bubbles = MessageBubbles(host, lifetime, presenter, reactions, media, voicePlayback, ::actions, ::export, ::mini, ::showSenderProfile)
    history = ChatHistory(list, presenter, latest, loading, bubbles, lifetime)
    list.post {
      if (list.isAttachedToWindow && !deferUntilTransitionEnds(history::showLoading)) {
        history.showLoading()
      }
    }
    results = items()
      .apply {
        this.setBackgroundColor(colors.surface)
        this.isVisible = false
      }
    content.addView(results, MATCH_PARENT, MATCH_PARENT)
    suggestions = root.put(items(), height = 140.dpi)
    banner = root.put(label("", 14, colors.primary)
      .single()
      .apply {
        this.isVisible = false
        this.pad(16, 10)
        this.setOnClickListener { resetMode() }
      })
    val emoji: ImageButton
    if (group) {
      emoji = iconButton(Glyph.EMOJI, R.string.chat_emoji) {}
      root.put(row()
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
        host, presenter, media, voicePlayback::stop,
        { permission, reply -> host.prompt(this@ChatActivity, permission, reply) },
        {
          keyboard.close()
          attachMedia()
        },
        ::submit,
        { history.sent() }
      )
      composer = privateBar
      input = privateBar.input
      emoji = privateBar.emoji
      root.put(privateBar.root)
    }
    keyboard = ChatKeyboard(input, root.put(FrameLayout(host), height = 0), emoji) { emojiText ->
      val updated = insertTextAtSelection(value(), emojiText)
      replace(updated, adjustTextEntities(before, updated.text, entities))
    }
    composer?.closeKeyboard = { keyboard.close() }
    input.doAfterTextChanged {
      val text = it.toString()
      entities = adjustTextEntities(before, text, entities)
      before = text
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
    watch(presenter.render.history, history::render)
    watch(presenter.render.suggestions, ::suggest)
    watch(presenter.mentionedUsers, ::showMentionedUser)
    watch(presenter.searchState, ::renderResults)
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
    chatTitle.text = title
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
      attachments.isVisible = allowMedia
      record.isVisible = allowMedia && !send.isVisible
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
            entry(user.name) {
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
      history.sent()
      presenter.sendMessage(text, reply?.data?.messageId, entities)
      replace(TextFieldValue(), emptyList())
      presenter.saveDraft("")
    }
    resetMode()
  }

  private fun resetMode() {
    banner.isVisible = false
    reply = null
    editing = null
    savedInput?.let { replace(it.first, it.second) }
    savedInput = null
    refreshInput()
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
    if (policy.canCopy) {
      add(R.string.chat_action_copy) {
        getSystemService(ClipboardManager::class.java)
          .setPrimaryClip(ClipData.newPlainText(null, policy.copyText))
      }
    }
    if (policy.canReply) {
      add(R.string.chat_action_reply) {
        resetMode()
        reply = item
        banner.text = getString(R.string.chat_reply_summary, getString(R.string.chat_replying_to, item.senderId),
          io.github.kerynex.android.modules.conversations.localizedMessage(host, item.content.previewText()))
        banner.isVisible = true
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
        choose(R.string.reactions_title, config.emojisList.map { emoji -> emoji to { reactions.toggle(message, emoji) } })
      }
    }
    if (policy.canRecall) {
      add(R.string.chat_action_recall) {
        confirm(R.string.chat_recall_confirm_title, getString(R.string.chat_recall_confirm_message)) { presenter.recallMessage(key) }
      }
    }
    if (policy.canDelete) {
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
            .setTitle(detail.second)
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
        add(ListRow(user.userId.toString(), user) { entry(user.nickname, user.username) })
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

  private fun search(enabled: Boolean) {
    if (enabled == searchBar.opened || (composer?.recording ?: false)) {
      return
    }
    if (enabled) {
      keyboard.stop()
    }
    searchBar.show(enabled)
    // Keep the timeline and its composer measured together while the search pane owns the IME.
    conversation.visibility = if (enabled) View.INVISIBLE else View.VISIBLE
    results.isVisible = enabled
    if (enabled) {
      ViewCompat.requestApplyInsets(results)
    } else {
      results.setKeyboardInset(0)
      keyboard.start()
    }
  }

  private fun renderResults(state: ChatSearchState) = with(host) {
    if (state.results.isEmpty() && !state.isLoading) {
      when {
        state.failed      -> results.emptyState(R.drawable.ic_ms_search_off, R.string.chat_search_retry, action = presenter::retrySearch)
        state.hasSearched -> results.emptyState(R.drawable.ic_ms_search_off, R.string.chat_search_empty)
        else              -> results.emptyState(R.drawable.ic_ms_search_off, R.string.chat_search_prompt, R.string.chat_search_local_hint)
      }
    }
    results.showLoading(state.results.isEmpty() && state.isLoading)
    results.showRows(buildList {
      state.results.forEach { message ->
        add(ListRow(message.messageId.toString(), message) {
          entry(searchResultSnippet(message.textSnippet, state.query)) {
            search(false)
            presenter.revealMessage(message.messageId)
          }
        })
      }
      if (isNotEmpty() && (state.hasMore || state.failed || state.isLoading)) {
        add(ListRow("status", state.isLoading to state.failed) {
          when {
            state.isLoading -> loadingIndicator()
            state.failed    -> action(caption(R.string.chat_search_retry), click = presenter::retrySearch)
            else            -> action(caption(R.string.chat_search_more), click = presenter::loadMoreSearchResults)
          }
        })
      }
    })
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
                  history.sent()
                  presenter.sendVoiceRecording(it)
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
            history.sent()
            presenter.sendVisualMedia(it)
          }
        }
      },
      getString(R.string.media_file) to {
        launch(this@ChatActivity, Intent(Intent.ACTION_OPEN_DOCUMENT)
          .setType("*/*")
          .addCategory(Intent.CATEGORY_OPENABLE)) {
          it?.data?.let { uri ->
            history.sent()
            presenter.sendFile(uri)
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
                history.sent()
                presenter.sendVisualMedia(uri)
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

  // Before Android 11, IME insets rely on adjustResize. Each pane handles its own keyboard.
  override val resizeForKeyboard get() = Build.VERSION_CODES.R > Build.VERSION.SDK_INT

  override fun insets(value: WindowInsetsCompat, bars: Int, keyboard: Int): Int {
    if (searchBar.opened) {
      results.setKeyboardInset(keyboardHeight(keyboard, bars))
    }
    return bars
  }

  override fun interceptBack(): Boolean {
    if (composer?.consumeBack() ?: false) {
      return true
    }
    if (searchBar.opened) {
      search(false)
      return true
    }
    return keyboard.close()
  }

  override fun onStart() {
    presenter.visible()
    composer?.start()
    if (searchBar.opened) {
      ViewCompat.requestApplyInsets(results)
    } else {
      keyboard.start()
    }
    super.onStart()
  }

  override fun onStop() {
    input.removeCallbacks(leaveGroup)
    voicePlayback.stop()
    if (!presenter.groupExited.value) {
      history.save()
    }
    if (draftReady && changed) {
      presenter.saveDraft(savedInput?.first?.text ?: input.text.toString(), savedInput?.second ?: entities)
    }
    voiceDialog?.dismiss()
    voiceDialog = null
    composer?.stop()
    keyboard.stop()
    searchBar.stop()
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
