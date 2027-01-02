package io.github.kerynex.android.base

import android.app.AlertDialog
import io.github.kerynex.android.client.FollowItem
import io.github.kerynex.android.client.Preference
import io.github.kerynex.android.client.ActionReview
import io.github.kerynex.android.client.RunStatus
import android.text.InputFilter
import android.text.InputType
import android.widget.EditText
import android.widget.CheckBox
import io.github.kerynex.android.core.previewText
import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.R
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.modules.settings.SafetyPresenter
import io.github.kerynex.android.widgets.notice
import java.text.DateFormat
import java.util.Date

internal fun reminderMillis(time: java.time.LocalDateTime, zone: java.time.ZoneId, now: Long): Long? {
  val offset = zone.rules.getValidOffsets(time).singleOrNull() ?: return null
  return time.toInstant(offset).toEpochMilli().takeIf { it > now }
}

internal fun reminderRoute(item: FollowItem, chat: String, id: Long, root: Long?, recalled: Boolean): String? {
  if (recalled || chat != item.chat.toString() || id != item.message || (root ?: id) != item.root) return null
  if (item.root !in 1..id) return null
  return Routes.chatRoute(chat, id, item.root)
}

internal class SafetyDialogs(
  private val host: LauncherActivity,
  private val presenter: SafetyPresenter,
  private val display: (AlertDialog.Builder) -> AlertDialog,
  private val picker: (AlertDialog) -> Unit,
  private val visible: () -> Boolean
) {
  private fun failed() = host.notice(host.getString(R.string.safety_failed))
  private fun ok() = host.notice(host.getString(R.string.safety_ok))
  private fun receipt(id: Long) = host.notice(host.getString(R.string.safety_receipt, id))
  private fun confirm(title: Int, text: String, yes: () -> Unit) {
    display(AlertDialog.Builder(host).setTitle(title).setMessage(text)
      .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.confirm) { _, _ -> yes() })
  }

  private fun input(title: Int, type: Int, limit: Int, done: (String) -> Unit) {
    val field = EditText(host).apply {
      inputType = type
      isSaveEnabled = false
      filters = arrayOf(InputFilter.LengthFilter(limit))
      setHint(title)
    }
    display(AlertDialog.Builder(host).setTitle(title).setView(field)
      .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.confirm) { _, _ ->
        val value = field.text.toString().trim()
        field.text.clear()
        if (value.isNotEmpty()) done(value) else failed()
      })
  }

  private fun status(item: ActionReview) = host.getString(when (item.status) {
    RunStatus.UNSPECIFIED -> R.string.task_unspecified
    RunStatus.QUEUED -> R.string.task_queued
    RunStatus.RUNNING -> R.string.task_running
    RunStatus.PENDING -> R.string.task_pending
    RunStatus.APPROVED -> R.string.task_approved
    RunStatus.SUCCEEDED -> R.string.task_succeeded
    RunStatus.REJECTED -> R.string.task_rejected
    RunStatus.CANCELLED -> R.string.task_cancelled
    RunStatus.EXPIRED -> R.string.task_expired
    RunStatus.FAILED -> R.string.task_failed
    RunStatus.REVOKED -> R.string.task_revoked
  })

  fun tasks(message: MessageData) {
    presenter.request({ presenter.reviews.list(it, message.conversationId.toLong(), message.messageId) }, ::failed) { items ->
      if (!visible()) return@request
      when (items.size) {
        0 -> host.notice(host.getString(R.string.task_none))
        1 -> review(items.first().id)
        else -> display(AlertDialog.Builder(host).setTitle(R.string.task_title)
          .setItems(items.map { "#${it.id} · Agent #${it.agent} · ${status(it)}" }.toTypedArray()) { _, i -> review(items[i].id) }
          .setNegativeButton(R.string.cancel, null))
      }
    }
  }

  private fun unavailable(id: Long) {
    if (visible()) display(AlertDialog.Builder(host).setMessage(R.string.task_unavailable)
      .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.task_refresh) { _, _ -> review(id) })
  }

  fun review(id: Long) {
    presenter.request({ presenter.reviews.load(it, id) }, { unavailable(id) }, ::showReview)
  }

  private fun showReview(item: ActionReview) {
    if (!visible()) return
    val text = buildString {
      append(host.getString(R.string.task_detail, item.id, item.run, item.version, item.agent, item.message, status(item)))
      if (item.target.isNotEmpty()) {
        val expiry = DateFormat.getDateTimeInstance().format(Date(item.expires))
        append("\n\n").append(host.getString(R.string.task_preview, item.target, expiry, item.content))
      }
      if (item.result.isNotBlank()) append("\n\n").append(item.result)
      if (item.failure.isNotBlank()) append("\n\n").append(item.failure)
    }
    val builder = AlertDialog.Builder(host).setTitle(R.string.task_title).setMessage(text)
      .setNeutralButton(R.string.task_refresh) { _, _ -> review(item.id) }
    if (item.status == RunStatus.PENDING) {
      builder.setPositiveButton(R.string.task_approve) { _, _ -> decide(item, true) }
        .setNegativeButton(R.string.task_reject) { _, _ -> decide(item, false) }
    } else builder.setNegativeButton(R.string.cancel, null)
      .setPositiveButton(R.string.work_history) { _, _ -> history(item.id) }
    val dialog = display(builder)
    if (item.status !in listOf(RunStatus.QUEUED, RunStatus.RUNNING, RunStatus.PENDING, RunStatus.APPROVED)) return
    val observer = presenter.observeReview(item, { visible() && dialog.isShowing }, { unavailable(item.id) }) { latest ->
      if (item.status == RunStatus.PENDING && latest.status == RunStatus.PENDING) {
        // Never swap new content under an approval gesture.
        changed(item.id)
      } else showReview(latest)
    }
    dialog.setOnDismissListener { observer.cancel() }
  }

  private fun changed(id: Long) {
    if (visible()) display(AlertDialog.Builder(host).setMessage(R.string.task_changed)
      .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.task_refresh) { _, _ -> review(id) })
  }

  private fun decide(item: ActionReview, approve: Boolean) {
    presenter.request({ presenter.reviews.decide(it, item, approve) }, { unavailable(item.id) }) { latest ->
      if (latest.status == RunStatus.PENDING) changed(latest.id) else showReview(latest)
    }
  }

  fun report(message: MessageData) {
    val reasons = listOf("spam" to R.string.safety_spam, "abuse" to R.string.safety_abuse,
      "fraud" to R.string.safety_fraud, "unsafe" to R.string.safety_unsafe, "other" to R.string.safety_other)
    display(AlertDialog.Builder(host).setTitle(R.string.safety_reportnote)
      .setItems(reasons.map { host.getString(it.second) }.toTypedArray()) { _, index ->
        presenter.request({ report(it, message.conversationId.toLong(), message.messageId, reasons[index].first) }, ::failed, ::receipt)
      }.setNegativeButton(R.string.cancel, null))
  }

  fun source(chat: Long, id: Long, done: (MessageData) -> Unit) {
    presenter.request({ source(it, chat, id) }, {
      if (visible()) host.notice(host.getString(R.string.chat_search_locate_missing))
    }) { if (visible()) done(it) }
  }

  fun share(message: MessageData) {
    input(R.string.safety_agent, InputType.TYPE_CLASS_NUMBER, 10) { value ->
      val id = value.toIntOrNull()?.takeIf { it > 0 } ?: return@input failed()
      presenter.request({ agent(id) }, ::failed) { recipient ->
        val file = when (message.content) {
          is MessageContent.File, is MessageContent.Video, is MessageContent.Image, is MessageContent.Audio -> true
          else -> false
        }
        val who = "${recipient.nickname} @${recipient.username} (#$id)"
        if (!visible()) return@request
        val preview = io.github.kerynex.android.modules.conversations.localizedMessage(host, message.previewText()).take(120)
        val consent = host.getString(R.string.safety_consent, message.messageId, who)
        val permission = CheckBox(host).apply {
          setText(R.string.safety_file)
          isSaveEnabled = false
        }
        val builder = AlertDialog.Builder(host).setTitle(R.string.safety_share).setMessage("$consent\n\n$preview")
          .setNegativeButton(R.string.cancel, null)
          .setPositiveButton(R.string.confirm) { _, _ ->
            if (file && !permission.isChecked) return@setPositiveButton
            presenter.request({ session ->
              val current = source(session, message.conversationId.toLong(), message.messageId)
              check(current.senderId == session.owner && current.updatedAt == message.updatedAt && current.content == message.content)
              grant(session, current.conversationId.toLong(), current.messageId, id, file)
            }, ::failed) { ok() }
          }
        if (file) builder.setView(permission)
        val dialog = display(builder)
        if (file) {
          val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
          button.isEnabled = false
          permission.setOnCheckedChangeListener { _, checked -> button.isEnabled = checked }
        }
      }
    }
  }

  private fun locate(chat: Long, id: Long) {
    source(chat, id) { message ->
      host.navigate(Routes.chatRoute(message.conversationId, message.messageId, message.threadRootId ?: message.messageId))
    }
  }

  private val filters = linkedMapOf(
    "" to R.string.flow_all,
    "inbox" to R.string.flow_inbox,
    "mentions" to R.string.flow_mentions,
    "threads" to R.string.flow_threads,
    "saved" to R.string.flow_saved,
    "pin" to R.string.flow_pin,
    "later" to R.string.flow_later,
    "media" to R.string.flow_media,
    "image" to R.string.flow_image,
    "video" to R.string.flow_video,
    "audio" to R.string.flow_audio,
    "file" to R.string.flow_file
  )

  private fun choose(title: Int, choices: List<Int>, action: (Int) -> Unit) {
    display(AlertDialog.Builder(host).setTitle(title)
      .setItems(choices.map { host.getString(it) }.toTypedArray()) { _, i -> action(choices[i]) }
      .setNegativeButton(R.string.cancel, null))
  }

  fun organize(chat: Long = 0, group: Int = 0, peer: Int = 0) {
    val choices = buildList {
      add(R.string.flow_advanced)
      add(R.string.fu_title)
      addAll(filters.values)
      add(R.string.flow_preferences)
      if (peer > 0) add(R.string.flow_presence)
      if (group > 0) {
        add(R.string.flow_invite)
        add(R.string.flow_revoke)
        add(R.string.flow_promote)
        add(R.string.flow_demote)
      }
      add(R.string.flow_join)
    }
    choose(R.string.flow_organize, choices) { action ->
      when (action) {
        R.string.fu_title -> choose(action, followViews.values.toList()) { choice ->
          followList(chat, followViews.entries.first { it.value == choice }.key)
        }
        R.string.flow_advanced -> advanced(chat)
        R.string.flow_preferences -> settings()
        R.string.flow_presence -> presence(peer)
        R.string.flow_invite -> confirm(action, host.getString(R.string.flow_warning)) { invite(group, false) }
        R.string.flow_revoke -> confirm(action, host.getString(action)) { invite(group, true) }
        R.string.flow_promote, R.string.flow_demote -> input(R.string.flow_member, InputType.TYPE_CLASS_NUMBER, 10) { value ->
          val id = value.toIntOrNull()?.takeIf { it > 0 } ?: return@input failed()
          presenter.request({ presenter.workspace.admin(it, group, id, action == R.string.flow_promote) }, ::failed) { ok() }
        }
        R.string.flow_join -> input(action, InputType.TYPE_CLASS_TEXT, 64, ::join)
        else -> search(chat = chat, view = filters.entries.first { it.value == action }.key)
      }
    }
  }

  private val followViews = linkedMapOf(
    "open" to R.string.fu_open, "due" to R.string.fu_due,
    "inbox" to R.string.fu_inbox, "completed" to R.string.fu_done
  )

  fun follow(chat: Long, id: Long) = changeFollow(FollowItem(chat, id), "create")

  private fun changeFollow(item: FollowItem, action: String, due: Long = 0, grant: Long = 0) {
    if (!visible()) return
    val request = java.util.UUID.randomUUID().toString()
    presenter.request({ presenter.workspace.changeFollowUp(it, item, action, due, grant, request) }, ::failed) {
      if (visible()) {
        if (!it) host.notice(host.getString(R.string.fu_conflict))
        followList(item.chat, if (action == "complete") "completed" else "open")
      }
    }
  }

  private fun followList(chat: Long, view: String, cursor: Long = 0) {
    presenter.loadFollowUps(chat, view, cursor, { offline ->
      if (visible() && offline) {
        val dialog = display(AlertDialog.Builder(host).setTitle(followViews.getValue(view))
          .setMessage(R.string.fu_reconnecting)
          .setPositiveButton(R.string.task_refresh) { _, _ -> followList(chat, view, cursor) }
          .setNegativeButton(R.string.cancel, null))
        val retry = presenter.observeFollowUps({ visible() && dialog.isShowing }, { false }, { dialog.dismiss() }) {
          dialog.dismiss()
          followList(chat, view, cursor)
        }
        dialog.setOnDismissListener { retry.cancel() }
      } else if (visible()) failed()
    }) { page ->
      if (!visible()) return@loadFollowUps
      val builder = AlertDialog.Builder(host).setTitle(followViews.getValue(view))
        .setNegativeButton(R.string.cancel, null)
      if (page.items.isEmpty()) builder.setMessage(R.string.safety_empty)
      else builder.setItems(page.items.map {
        val due = if (it.due > 0) DateFormat.getDateTimeInstance().format(Date(it.due)) else ""
        val delivery = when {
          it.pending -> host.getString(R.string.fu_pending)
          it.published > 0 -> host.getString(R.string.fu_sent, it.published)
          else -> ""
        }
        "#${it.chat}/${it.message}  $due\n${it.text}" + if (delivery.isBlank()) "" else "\n$delivery"
      }.toTypedArray()) { _, i -> followActions(page.items[i]) }
      if (page.next > 0) builder.setPositiveButton(R.string.flow_older) { _, _ -> followList(chat, view, page.next) }
      val dialog = display(builder)
      val watch = presenter.observeFollowUps({ visible() && dialog.isShowing }, {
        presenter.workspace.followUps(it, chat, view, cursor) == page
      }, { dialog.dismiss() }) {
        dialog.dismiss()
        if (visible()) followList(chat, view, cursor)
      }
      dialog.setOnDismissListener { watch.cancel() }
    }
  }

  private fun followActions(item: FollowItem) {
    val choices = buildList {
      add(R.string.fu_source)
      if (item.task > 0) {
        add(R.string.fu_review)
        if (item.published > 0) add(R.string.fu_open_reply)
        else if (!item.completed && !item.pending) add(R.string.fu_publish)
      }
      if (item.completed) add(R.string.fu_reopen)
      else {
        add(R.string.fu_change)
        if (item.due > 0) add(R.string.fu_clear)
        add(R.string.fu_complete)
        if (item.task == 0L) add(R.string.fu_delegate)
      }
      add(R.string.fu_delete)
    }
    choose(R.string.fu_title, choices) { action ->
      when (action) {
        R.string.fu_source -> source(item.chat, item.message) { message ->
          val route = reminderRoute(item, message.conversationId, message.messageId, message.threadRootId, message.recalled)
          if (route != null) host.navigate(route) else host.notice(host.getString(R.string.chat_search_locate_missing))
        }
        R.string.fu_open_reply -> locate(item.chat, item.published)
        R.string.fu_review -> review(item.task)
        R.string.fu_publish -> previewPublication(item)
        R.string.fu_reopen -> changeFollow(item, "reopen")
        R.string.fu_complete -> changeFollow(item, "complete")
        R.string.fu_clear -> changeFollow(item, "reschedule")
        R.string.fu_delete -> confirm(action, host.getString(R.string.fu_delete_note)) { changeFollow(item, "delete") }
        R.string.fu_delegate -> delegate(item)
        R.string.fu_change -> schedule(item)
      }
    }
  }

  private fun previewPublication(item: FollowItem) {
    presenter.request({ presenter.reviews.load(it, item.task) }, ::failed) { task ->
      if (!visible()) return@request
      if (task.status != RunStatus.SUCCEEDED || task.content.isBlank()) {
        showReview(task)
        return@request
      }
      val prompt = host.getString(R.string.fu_preview, item.chat, item.message) + "\n\n" + task.content
      confirm(R.string.fu_publish, prompt) {
        presenter.request({ presenter.workspace.publishFollowUp(it, item, task) }, ::failed) { id ->
          if (visible()) {
            if (id > 0) locate(item.chat, id) else followList(item.chat, "open")
          }
        }
      }
    }
  }

  private fun delegate(item: FollowItem, before: Long = 0) {
    presenter.request({ grants(it, before) }, ::failed) { page ->
      if (!visible()) return@request
      val rows = page.filter { it.chat == item.chat && it.message == item.message && it.expiry > System.currentTimeMillis() }
      val builder = AlertDialog.Builder(host).setTitle(R.string.fu_delegate).setNegativeButton(R.string.cancel, null)
      if (rows.isEmpty()) builder.setMessage(R.string.fu_none)
      else builder.setItems(rows.map { row ->
        host.getString(R.string.safety_until, row.agent, row.chat, row.message, DateFormat.getDateTimeInstance().format(Date(row.expiry))) +
          if (row.file) " · " + host.getString(R.string.safety_attachment) else ""
      }.toTypedArray()) { _, index ->
        val row = rows[index]
        confirm(R.string.fu_delegate, host.getString(R.string.fu_ask, row.agent) + "\n" + item.text) {
          changeFollow(item, "delegate", grant = row.id)
        }
      }
      if (page.isNotEmpty()) builder.setPositiveButton(R.string.flow_older) { _, _ -> delegate(item, page.last().id) }
      display(builder)
    }
  }

  private fun schedule(item: FollowItem) {
    val zone = java.time.ZoneId.systemDefault()
    val start = java.time.ZonedDateTime.now(zone).plusHours(1)
    picker(android.app.DatePickerDialog(host, { _, year, month, day ->
      if (visible()) picker(android.app.TimePickerDialog(host, { _, hour, minute ->
        val time = java.time.LocalDateTime.of(year, month + 1, day, hour, minute)
        val due = reminderMillis(time, zone, System.currentTimeMillis())
        if (visible()) {
          if (due == null) {
            host.notice(host.getString(R.string.fu_now))
          } else confirm(R.string.fu_change, DateFormat.getDateTimeInstance().format(Date(due))) {
            changeFollow(item, "reschedule", due)
          }
        }
      }, start.hour, start.minute, android.text.format.DateFormat.is24HourFormat(host)))
    }, start.year, start.monthValue - 1, start.dayOfMonth))
  }

  private fun advanced(current: Long) {
    val form = android.widget.LinearLayout(host).apply { orientation = android.widget.LinearLayout.VERTICAL }
    fun field(hint: Int, numeric: Boolean = false) = EditText(host).apply {
      isSaveEnabled = false
      setHint(hint)
      if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
      form.addView(this)
    }
    val text = field(R.string.work_search)
    val chat = field(R.string.flow_chat, true)
    if (current > 0) chat.setText(current.toString())
    val sender = field(R.string.work_sender, true)
    val from = field(R.string.flow_from)
    val until = field(R.string.flow_until)
    val filter = android.widget.Spinner(host).apply {
      adapter = android.widget.ArrayAdapter(host, android.R.layout.simple_spinner_dropdown_item, filters.values.map { host.getString(it) })
      form.addView(this)
    }
    fun date(field: EditText): Long {
      val value = field.text.toString().trim()
      if (value.isEmpty()) return 0
      val format = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply { isLenient = false }
      return format.parse(value)?.also { require(format.format(it) == value) }?.time ?: error("Invalid date")
    }
    display(AlertDialog.Builder(host).setTitle(R.string.flow_advanced)
      .setView(android.widget.ScrollView(host).apply { addView(form) })
      .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.confirm) { _, _ ->
        runCatching {
          search(query = text.text.toString(), sender = sender.text.toString().ifEmpty { "0" }.toInt(),
            chat = chat.text.toString().ifEmpty { "0" }.toLong(), from = date(from), until = date(until),
            view = filters.keys.elementAt(filter.selectedItemPosition))
        }.onFailure { failed() }
      })
  }

  fun mark(chat: Long, id: Long, kind: String, enabled: Boolean = true) {
    presenter.request({ presenter.workspace.mark(it, chat, id, kind, enabled) }, ::failed) { ok() }
  }

  fun forward(chat: Long, ids: List<Long>, done: () -> Unit) {
    if (ids.size !in 1..20) return failed()
    presenter.request({ presenter.conversations.getConversations(100) }, ::failed) { rows ->
      if (!visible()) return@request
      if (rows.isEmpty()) return@request failed()
      val options = rows.map { "${it.displayName.orEmpty()} #${it.conversationId}" }.toTypedArray()
      display(AlertDialog.Builder(host).setTitle(R.string.flow_forward).setItems(options) { _, index ->
        val target = rows[index].conversationId.toLong()
        choose(R.string.flow_forward, listOf(R.string.flow_separate, R.string.flow_merged)) { mode ->
          val batch = kotlin.random.Random.nextLong(1, Long.MAX_VALUE - 20)
          fun send() {
            presenter.request({ presenter.workspace.forward(it, chat, ids, target, mode == R.string.flow_merged, batch) },
              { if (visible()) confirm(R.string.flow_forward, host.getString(R.string.flow_forward_note), ::send) }) { done(); ok() }
          }
          send()
        }
      }.setNegativeButton(R.string.cancel, null))
    }
  }

  private fun settings() {
    presenter.request({ presenter.workspace.settings(it) }, ::failed) { current ->
      if (!visible()) return@request
      val keywords = EditText(host).apply {
        isSaveEnabled = false
        filters = arrayOf(InputFilter.LengthFilter(256))
        setHint(R.string.flow_keywords)
        setText(current.keywords)
      }
      val share = CheckBox(host).apply {
        setText(R.string.flow_sharing)
        isChecked = current.sharing
      }
      val form = android.widget.LinearLayout(host).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        addView(keywords)
        addView(share)
      }
      display(AlertDialog.Builder(host).setTitle(R.string.flow_preferences).setView(form)
        .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.confirm) { _, _ ->
          val edit = current.copy(keywords = keywords.text.toString(), sharing = share.isChecked)
          presenter.request({ presenter.workspace.settings(it, edit) }, ::failed) { ok() }
        })
    }
  }

  private fun presence(peer: Int) {
    presenter.request({ presenter.workspace.presence(it, peer) }, ::failed) { info ->
      host.notice(when {
        !info.visible -> host.getString(R.string.flow_private)
        info.online -> host.getString(R.string.flow_online)
        info.seen > 0 -> host.getString(R.string.flow_seen, DateFormat.getDateTimeInstance().format(Date(info.seen)))
        else -> host.getString(R.string.flow_offline)
      })
    }
  }

  private fun invite(group: Int, revoke: Boolean) {
    presenter.request({ presenter.workspace.invite(it, group, revoke) }, ::failed) { token ->
      if (!visible()) return@request
      if (revoke) return@request ok()
      val url = "kerynex://join/$token"
      val size = 384
      val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(url, com.google.zxing.BarcodeFormat.QR_CODE, size, size)
      val pixels = IntArray(size * size) { if (matrix[it % size, it / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
      val qr = android.widget.ImageView(host).apply {
        setImageBitmap(android.graphics.Bitmap.createBitmap(pixels, size, size, android.graphics.Bitmap.Config.ARGB_8888))
        adjustViewBounds = true
      }
      display(AlertDialog.Builder(host).setTitle(R.string.flow_invite).setView(qr).setMessage(url)
        .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.chat_action_copy) { _, _ ->
          val clip = android.content.ClipData.newPlainText(null, url)
          clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
          host.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
        })
    }
  }

  fun join(link: String) {
    if (!Regex("kerynex://join/[a-zA-Z0-9_-]{43}").matches(link)) return failed()
    confirm(R.string.flow_join, link) {
      presenter.request({ presenter.workspace.join(it, link.substringAfterLast('/')) }, ::failed) { ok() }
    }
  }

  fun draft(chat: Long, root: Long, text: String, anchor: Long, use: (String, Long) -> Unit, jump: (Long) -> Unit) {
    presenter.request({ presenter.workspace.state(it, chat, root) }, ::failed) { saved ->
      if (!visible()) return@request
      val actions = buildList {
        add(R.string.flow_upload)
        if (saved.text.isNotEmpty()) {
          add(R.string.flow_download)
          add(R.string.flow_clear)
        }
        if (saved.anchor > 0) add(R.string.flow_resume)
      }
      val preview = host.getString(R.string.flow_draft_note) + "\n" + saved.text.take(100)
      display(AlertDialog.Builder(host).setTitle(preview)
        .setItems(actions.map { host.getString(it) }.toTypedArray()) { _, index ->
          when (actions[index]) {
            R.string.flow_download -> use(saved.text, saved.version)
            R.string.flow_resume -> jump(saved.anchor)
            else -> {
              val clear = actions[index] == R.string.flow_clear
              val edit = saved.copy(text = if (clear) "" else text, anchor = anchor)
              presenter.request({ presenter.workspace.state(it, chat, root, edit) }, ::failed) { result ->
                if (result.conflict) host.notice(host.getString(R.string.flow_conflict))
                else {
                  if (!clear) use(text, result.version)
                  ok()
                }
              }
            }
          }
        }.setNegativeButton(R.string.cancel, null))
    }
  }

  private fun workspace() {
    val options = listOf(R.string.work_search, R.string.work_unread, R.string.work_files,
      R.string.work_sender, R.string.work_thread, R.string.work_history, R.string.work_memory, R.string.flow_organize)
    display(AlertDialog.Builder(host).setTitle(R.string.work_title)
      .setItems(options.map { host.getString(it) }.toTypedArray()) { _, index ->
        when (index) {
          0 -> input(R.string.work_search, InputType.TYPE_CLASS_TEXT, 128) { search(it) }
          1 -> search(unread = true)
          2 -> search(files = true)
          3 -> input(R.string.work_sender, InputType.TYPE_CLASS_NUMBER, 10) { value ->
            value.toIntOrNull()?.takeIf { it > 0 }?.let { search(sender = it) } ?: failed()
          }
          4 -> input(R.string.work_thread, InputType.TYPE_CLASS_TEXT, 40) { value ->
            val ids = value.split('/').map { it.trim().toLongOrNull() ?: 0 }
            if (ids.size == 2 && ids.all { it > 0 }) search(chat = ids[0], root = ids[1]) else failed()
          }
          5 -> input(R.string.work_history, InputType.TYPE_CLASS_NUMBER, 19) { value ->
            value.toLongOrNull()?.takeIf { it > 0 }?.let { history(it) } ?: failed()
          }
          6 -> memories()
          7 -> organize()
        }
      }.setNegativeButton(R.string.cancel, null))
  }

  private fun search(query: String = "", unread: Boolean = false, files: Boolean = false,
    sender: Int = 0, chat: Long = 0, root: Long = 0, view: String = "",
    from: Long = 0, until: Long = 0, before: Long = 0) {
    presenter.request({ presenter.workspace.search(it, query, unread, files, sender, chat, root, view, from, until, before) }, ::failed) { page ->
      if (!visible()) return@request
      val builder = AlertDialog.Builder(host).setTitle(if (page.truncated) R.string.work_partial else R.string.work_title)
        .setNegativeButton(R.string.cancel, null)
      if (view == "inbox") builder.setNeutralButton(R.string.fu_inbox) { _, _ -> followList(chat, "inbox") }
      if (page.hits.isEmpty()) builder.setMessage(R.string.safety_empty)
      else builder.setItems(page.hits.map { "#${it.sender} · ${it.chat}/${it.id}\n${it.excerpt}" }.toTypedArray()) { _, index ->
        val row = page.hits[index]
        if (view in setOf("saved", "later", "pin")) {
          choose(R.string.flow_organize, listOf(R.string.flow_locate, R.string.flow_remove, R.string.fu_add)) {
            when (it) {
              R.string.flow_locate -> locate(row.chat, row.id)
              R.string.fu_add -> follow(row.chat, row.id)
              else -> mark(row.chat, row.id, view, false)
            }
          }
        } else locate(row.chat, row.id)
      }
      if (page.next > 0) builder.setPositiveButton(R.string.flow_older) { _, _ ->
        search(query, unread, files, sender, chat, root, view, from, until, page.next)
      }
      val dialog = display(builder)
      val observer = presenter.observeWorkspace({ visible() && dialog.isShowing }, {
        presenter.workspace.search(it, query, unread, files, sender, chat, root, view, from, until, before) == page
      }) { dialog.dismiss() }
      dialog.setOnDismissListener { observer.cancel() }
    }
  }

  private fun history(id: Long) {
    presenter.request({ presenter.workspace.drafts(it, id) }, ::failed) { page ->
      if (!visible()) return@request
      val text = buildString {
        append(host.getString(R.string.work_audience, page.agent, page.chat, page.source))
        for (draft in page.revisions) {
          append("\n\nR${draft.run} · v${draft.version}\n${draft.content}")
          if (draft.removed.isNotEmpty()) append("\n− ${draft.removed}")
          if (draft !== page.revisions.first() && draft.added.isNotEmpty()) append("\n+ ${draft.added}")
        }
      }
      val dialog = display(AlertDialog.Builder(host).setTitle(R.string.work_history).setMessage(text)
        .setNegativeButton(R.string.cancel, null)
        .setNeutralButton(R.string.work_memory) { _, _ -> editMemory(Preference(page.chat, page.agent)) }
        .setPositiveButton(R.string.safety_source) { _, _ -> locate(page.chat, page.source) })
      val observer = presenter.observeWorkspace({ visible() && dialog.isShowing }, {
        presenter.workspace.drafts(it, id) == page
      }) { dialog.dismiss() }
      dialog.setOnDismissListener { observer.cancel() }
    }
  }

  private fun memories() {
    presenter.request({ presenter.workspace.memories(it) }, ::failed) { rows ->
      if (!visible()) return@request
      val builder = AlertDialog.Builder(host).setTitle(R.string.work_memory)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.work_new) { _, _ ->
          presenter.request({ grants(it, 0) }, ::failed) { grants ->
            if (visible()) {
              val scopes = grants.map { Preference(it.chat, it.agent) }.distinct()
              if (scopes.isEmpty()) host.notice(host.getString(R.string.safety_empty))
              else display(AlertDialog.Builder(host).setTitle(R.string.work_new)
                .setItems(scopes.map { host.getString(R.string.work_scope, it.agent, it.chat) }.toTypedArray()) { _, i ->
                  editMemory(scopes[i])
                })
            }
          }
        }
      if (rows.isEmpty()) builder.setMessage(R.string.safety_empty)
      else builder.setItems(rows.map { host.getString(R.string.work_scope, it.agent, it.chat) + "\n" + it.text }.toTypedArray()) { _, i ->
        editMemory(rows[i])
      }
      display(builder)
    }
  }

  private fun editMemory(scope: Preference) {
    val field = EditText(host).apply {
      inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
      isSaveEnabled = false
      filters = arrayOf(InputFilter.LengthFilter(512))
      setHint(R.string.work_memory)
      setText(scope.text)
    }
    fun save(value: String) {
      presenter.request({ presenter.workspace.save(it, scope, value) }, ::failed) { if (visible()) memories() }
    }
    val builder = AlertDialog.Builder(host).setTitle(R.string.work_memory)
      .setMessage(host.getString(R.string.work_consent, scope.agent, scope.chat)).setView(field)
      .setNegativeButton(R.string.cancel, null)
      .setPositiveButton(R.string.work_save) { _, _ ->
        val value = field.text.toString().trim()
        if (value.isNotEmpty()) save(value) else failed()
      }
    if (scope.version > 0) builder.setNeutralButton(R.string.work_forget) { _, _ ->
      confirm(R.string.work_forget, host.getString(R.string.work_scope, scope.agent, scope.chat)) { save("") }
    }
    display(builder)
  }

  fun open() {
    val options = listOf(R.string.safety_support, R.string.safety_cases, R.string.safety_grants, R.string.work_title, R.string.safety_delete)
    display(AlertDialog.Builder(host).setTitle(R.string.safety_safety)
      .setItems(options.map { host.getString(it) }.toTypedArray()) { _, index ->
        when (index) {
          0 -> input(R.string.safety_detail, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, 1000) { detail ->
            presenter.request({ support(it, detail) }, ::failed, ::receipt)
          }
          1 -> cases(0)
          2 -> grants(0)
          3 -> workspace()
          4 -> confirm(R.string.safety_delete, host.getString(R.string.safety_warning)) {
            presenter.request({ request(it) }, ::failed) { token ->
              input(R.string.safety_code, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 6) { code ->
                if (code.length != 6) return@input failed()
                confirm(R.string.safety_delete, host.getString(R.string.safety_final)) {
                  presenter.request({ delete(it, token, code) }, ::failed) {
                    presenter.clearSession()
                    host.authenticate(false)
                  }
                }
              }
            }
          }
        }
      }.setNegativeButton(R.string.cancel, null))
  }

  private fun caseLabel(value: String): String = when (value) {
    "spam" -> host.getString(R.string.safety_spam)
    "abuse" -> host.getString(R.string.safety_abuse)
    "fraud" -> host.getString(R.string.safety_fraud)
    "unsafe" -> host.getString(R.string.safety_unsafe)
    "other" -> host.getString(R.string.safety_other)
    "support" -> host.getString(R.string.safety_case_support)
    "web_support" -> host.getString(R.string.safety_case_web_support)
    "moderation_notice" -> host.getString(R.string.safety_case_moderation_notice)
    "open" -> host.getString(R.string.safety_case_open)
    "resolved" -> host.getString(R.string.safety_case_resolved)
    "dismissed" -> host.getString(R.string.safety_case_dismissed)
    "restricted" -> host.getString(R.string.safety_case_restricted)
    "restored" -> host.getString(R.string.safety_case_restored)
    else -> value
  }

  private fun cases(before: Long) {
    presenter.request({ cases(it, before) }, ::failed) { rows ->
      val text = rows.joinToString("\n\n") { "#${it.id} · ${caseLabel(it.reason)} · ${caseLabel(it.status)}\n${it.reply}" }
      val builder = AlertDialog.Builder(host).setTitle(R.string.safety_cases)
        .setMessage(text.ifBlank { host.getString(R.string.safety_empty) }).setNegativeButton(R.string.cancel, null)
      if (rows.size == 50) builder.setPositiveButton(R.string.safety_more) { _, _ -> cases(rows.last().id) }
      display(builder)
    }
  }

  private fun grants(before: Long) {
    presenter.request({ grants(it, before) }, ::failed) { rows ->
      if (!visible()) return@request
      val labels = rows.map { row ->
        host.getString(R.string.safety_until, row.agent, row.chat, row.message, DateFormat.getDateTimeInstance().format(Date(row.expiry))) +
          if (row.file) " · " + host.getString(R.string.safety_attachment) else ""
      }
      val builder = AlertDialog.Builder(host).setTitle(R.string.safety_grants).setNegativeButton(R.string.cancel, null)
      if (rows.isEmpty()) builder.setMessage(R.string.safety_empty)
      else builder.setItems(labels.toTypedArray()) { _, index ->
        val row = rows[index]
        display(AlertDialog.Builder(host).setTitle(R.string.safety_grants)
          .setMessage(labels[index] + "\n" + host.getString(R.string.safety_revoke))
          .setNegativeButton(R.string.cancel, null)
          .setNeutralButton(R.string.safety_source) { _, _ ->
            source(row.chat, row.message) { message ->
              host.navigate(Routes.chatRoute(message.conversationId, message.messageId, message.threadRootId ?: message.messageId))
            }
          }
          .setPositiveButton(R.string.safety_stop) { _, _ ->
            presenter.request({ revoke(it, row.id) }, ::failed) {
              if (visible()) {
                ok()
                grants(0)
              }
            }
          })
      }
      if (rows.size == 50) builder.setPositiveButton(R.string.safety_more) { _, _ -> grants(rows.last().id) }
      display(builder)
    }
  }
}
