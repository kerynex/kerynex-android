package io.github.kerynex.android.base

import android.app.AlertDialog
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

internal class SafetyDialogs(
  private val host: LauncherActivity,
  private val presenter: SafetyPresenter,
  private val display: (AlertDialog.Builder) -> AlertDialog,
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

  fun open() {
    val options = listOf(R.string.safety_support, R.string.safety_cases, R.string.safety_grants, R.string.safety_delete)
    display(AlertDialog.Builder(host).setTitle(R.string.safety_safety)
      .setItems(options.map { host.getString(it) }.toTypedArray()) { _, index ->
        when (index) {
          0 -> input(R.string.safety_detail, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, 1000) { detail ->
            presenter.request({ support(it, detail) }, ::failed, ::receipt)
          }
          1 -> cases(0)
          2 -> grants(0)
          3 -> confirm(R.string.safety_delete, host.getString(R.string.safety_warning)) {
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
