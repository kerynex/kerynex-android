package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.ktv.dpf
import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.inputmethod.InputMethodManager
import android.widget.*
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

internal class ChatActivity(private val conversationID: String, private var explicit: Long) : BaseActivity(Routes.chatRoute(conversationID)) {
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
  private lateinit var status: TextView
  private lateinit var suggestions: RecyclerView
  private lateinit var searchBox: LinearLayout
  private lateinit var results: RecyclerListView
  private lateinit var query: EditText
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

  override fun onCreateView(): View = with(host) {
    val root = column()
    val heading = root.put(row()
      .apply {
        put(iconButton(Glyph.BACK, R.string.back) { back() })
        chatTitle = grow(label(caption(R.string.chat_title), 19, bold = true)
          .single())
        chatTitle.setOnClickListener {
          val state = presenter.uiState.value
          if (state.isGroupConversation) {
            conversationID.toIntOrNull()
              ?.let { open(Routes.groupDetailRoute(it)) }
          } else if (0 < state.conversationPeerId) {
            presenter.showMentionedUser(state.conversationPeerId)
          }
        }
        put(iconButton(Glyph.SEARCH, R.string.chat_search) { search(true) })
        tools = put(iconButton(Glyph.DISCOVER, R.string.chat_agent_tools) { showTools() })
        this.minimumHeight = 54.dpi
      })
    heading.setBackgroundColor(colors.surface)
    status = root.put(label("", 13, colors.primary)
      .center()
      .apply {
        pad(10, 5)
        setOnClickListener { presenter.retryLoad() }
      })
    val body = root.grow(FrameLayout(host))
    body.setBackgroundColor(colors.surfaceVariant)
    val list = items()
    list.emptyState(R.drawable.ic_ms_chat_bubble, R.string.chat_empty, R.string.chat_empty_desc)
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
    history = ChatHistory(list, presenter, latest, MessageBubbles(host, lifetime, presenter, reactions, media, ::actions, ::export, ::mini))
    searchBox = column()
      .apply {
        setBackgroundColor(colors.surface)
        this.isVisible = false
        put(row()
          .apply {
            query = grow(field(R.string.chat_search_local_hint))
            query.doAfterTextChanged { presenter.setSearchQuery(it.toString()) }
            put(iconButton(Glyph.CLOSE, R.string.chat_close_search) { search(false) })
          })
        results = grow(items())
      }
    body.addView(searchBox, MATCH_PARENT, MATCH_PARENT)
    suggestions = root.put(items(), height = 140.dpi)
    banner = root.put(label("", 14, colors.primary)
      .single()
      .apply {
        this.isVisible = false
        pad(16, 10)
        setOnClickListener { resetMode() }
      })
    val emoji = iconButton(Glyph.EMOJI, R.string.chat_emoji) {}
    root.put(row()
      .apply {
        pad(3, 6)
        attachments = put(iconButton(Glyph.ADD, R.string.chat_add_attachment) { attachMedia() })
        put(emoji)
        input = grow(field(R.string.chat_placeholder)
          .apply {
            this.isSingleLine = false
            this.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            this.maxLines = 5
            this.minHeight = 55.dpi
            setPadding(12.dpi, 17.dpi, 12.dpi, 8.dpi)
          })
        record = put(iconButton(Glyph.MIC, R.string.voice_record) { voice() })
        send = put(iconButton(Glyph.SEND, R.string.chat_send) { submit() })
          .apply {
            this.background = box(colors.primary, 28)
            setImageDrawable(symbol(Glyph.SEND, colors.onPrimary))
          }
      })
    keyboard = ChatKeyboard(root, input, root.put(FrameLayout(host), height = 0), emoji) { emojiText ->
      val updated = insertTextAtSelection(value(), emojiText)
      replace(updated, adjustTextEntities(before, updated.text, entities))
    }
    input.doAfterTextChanged {
      val text = it.toString()
      entities = adjustTextEntities(before, text, entities)
      before = text
      changed = true
      refreshInput()
    }
    refreshInput()
    watch(presenter.uiState, ::render)
    watch(presenter.searchState, ::renderResults)
    watch(reactions.state, ::renderReactions)
    watch(client.get().features) {
      allowMedia = it?.media ?: false
      refreshInput()
    }
    watch(presenter.groupExited) { exited ->
      if (exited) {
        presenter.remember(null)
        input.post { if (lifetime.isActive) { back() } }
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
    root
  }

  private fun render(state: ChatUiState) = with(host) {
    chatTitle.text = state.conversationTitle.ifBlank {
      if (state.isGroupConversation) getString(R.string.chat_group_fallback, conversationID) else getString(R.string.chat_conversation_fallback, conversationID)
    }
    chatTitle.contentDescription = if (state.isGroupConversation) getString(R.string.chat_group_details_hint) else chatTitle.text
    tools.isVisible = null != state.agentInfo || state.agentToolsLoadFailed
    status.text = when {
      state.isLoading || state.isLocatingMessage -> getString(R.string.loading)
      null != state.mediaUploadName              -> getString(R.string.media_uploading, state.mediaUploadName)
      null != state.error                        -> if (state.messages.isEmpty()) getString(R.string.chat_load_failed_desc) else getString(R.string.chat_load_failed)
      else                                       -> ""
    }
    status.isVisible = status.text.isNotBlank()
    history.render(state)
    suggest(state)
    state.mentionedUser?.let { user ->
      presenter.dismissMentionedUser()
      show(
        AlertDialog.Builder(host)
          .setTitle(user.displayName())
          .setMessage(user.username)
          .setNegativeButton(R.string.cancel, null)
          .setPositiveButton(R.string.profile_message) { _, _ -> contact(user.userId) }
      )
    }
  }

  private fun refreshInput() {
    send.isVisible = input.text.isNotBlank()
    attachments.isVisible = allowMedia
    record.isVisible = allowMedia && !send.isVisible
    suggest(presenter.uiState.value)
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

  private fun suggest(state: ChatUiState) = with(host) {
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
    if (null != command && null != state.agentInfo) {
      filteredAgentCommands(state.agentInfo.commands, command)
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
    if (state.error) {
      notice(getString(R.string.reactions_failed))
      reactions.dismiss()
      return@with
    }
    val detail = state.details ?: return@with
    val list = reactionList ?: items()
      .also {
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
    list.emptyState(R.drawable.ic_ms_person, if (state.loading) R.string.loading else R.string.reactions_empty)
    list.showRows(buildList {
      state.users.forEach { user ->
        add(ListRow(user.userId.toString(), user) { entry(user.nickname, user.username) })
      }
      if (state.hasMore) {
        add(ListRow("more", state.loading) { action(caption(R.string.conversations_load_more), click = reactions::loadMore) })
      }
    })
  }

  private fun search(enabled: Boolean) {
    searchBox.isVisible = enabled
    if (enabled) {
      keyboard.close()
      query.requestFocus()
      host.getSystemService(InputMethodManager::class.java)
        .showSoftInput(query, 0)
    } else {
      query.hideIme()
      query.text.clear()
      presenter.closeSearch()
    }
  }

  private fun renderResults(state: ChatSearchState) = with(host) {
    results.showRows(buildList {
      state.results.forEach { message ->
        add(ListRow(message.messageId.toString(), message) {
          entry(searchResultSnippet(message.textSnippet, state.query)) {
            search(false)
            presenter.revealMessage(message.messageId)
          }
        })
      }
      val label = when {
        state.failed            -> R.string.chat_search_retry
        state.isLoading         -> R.string.loading
        state.hasMore           -> R.string.chat_search_more
        !state.hasSearched      -> R.string.chat_search_prompt
        state.results.isEmpty() -> R.string.chat_search_empty
        else                    -> null
      }
      if (null != label && isEmpty()) {
        results.emptyState(R.drawable.ic_ms_search_off, label) {
          if (state.failed) {
            presenter.retrySearch()
          }
        }
      } else if (null != label) {
        add(ListRow("status", label) {
          action(getString(label)) {
            if (state.failed) {
              presenter.retrySearch()
            } else if (state.hasMore) {
              presenter.loadMoreSearchResults()
            }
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
        recorder.start()
        voiceDialog = show(
          AlertDialog.Builder(host)
            .setTitle(R.string.voice_recording)
            .setNegativeButton(R.string.voice_cancel, null)
            .setPositiveButton(R.string.voice_send) { _, _ ->
              runCatching { recorder.stop() }
                .onSuccess(presenter::sendVoiceRecording)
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
        launch(this@ChatActivity, intent) { it?.data?.let(presenter::sendVisualMedia) }
      },
      getString(R.string.media_file) to {
        launch(this@ChatActivity, Intent(Intent.ACTION_OPEN_DOCUMENT)
          .setType("*/*")
          .addCategory(Intent.CATEGORY_OPENABLE)) {
          it?.data?.let(presenter::sendFile)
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

  override fun insets(value: WindowInsetsCompat, bars: Int, keyboard: Int): Int {
    this.keyboard.insets(keyboardHeight(keyboard, bars))
    return bars
  }

  override fun interceptBack(): Boolean {
    if (searchBox.isVisible) {
      search(false)
      return true
    }
    return keyboard.close()
  }

  override fun onStart() {
    presenter.visible()
    super.onStart()
  }

  override fun onStop() {
    if (!presenter.groupExited.value) {
      history.save()
    }
    if (draftReady && changed) {
      presenter.saveDraft(savedInput?.first?.text ?: input.text.toString(), savedInput?.second ?: entities)
    }
    voiceDialog?.dismiss()
    voiceDialog = null
    if (recorder.isRecording) {
      recorder.cancel()
    }
    presenter.hidden()
    super.onStop()
  }

  override fun onDestroy() {
    history.destroy()
    keyboard.destroy()
    super.onDestroy()
  }
}
