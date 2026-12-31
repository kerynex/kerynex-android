package io.github.kerynex.android.modules.agents

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.*
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal class AgentAdminActivity(private val id: Int) : BaseActivity(Routes.agentRoute(id)) {
  private val presenter by lazy { own(providers.agentAdmin.create(id)) }
  private val buttons = mutableMapOf<AgentOperation, ProgressButton>()
  private lateinit var body: LinearLayout
  private lateinit var prefix: TextView
  private lateinit var secretPrefix: TextView
  private lateinit var updated: TextView
  private var rendered = false
  private var showingCredentials = false

  override fun onCreateView(): View = with(host) {
    body = column()
      .apply { this.pad(20, 16) }
    val container = FrameLayout(host)
    val progress = loadingIndicator()
    container.addView(scrollForm(body))
    container.addView(progress, FrameLayout.LayoutParams(48.dpi, 48.dpi, Gravity.CENTER))
    if (0 == id) {
      createForm()
    }
    watch(presenter.state) { state ->
      progress.isVisible = AgentOperation.LOAD == state.working
      if (null != state.failure) {
        body.removeAllViews()
        body.put(label(caption(state.failure), 16, colors.error))
        body.put(action(caption(R.string.retry), click = presenter::load))
      } else if (null != state.profile) {
        if (!rendered) {
          rendered = true
          body.removeAllViews()
          editForm(state.profile)
        }
        val profile = state.profile
        prefix.text = getString(R.string.agent_token_prefix, profile.tokenPrefix)
        secretPrefix.text = getString(R.string.agent_secret_prefix, profile.secretPrefix)
        updated.text = getString(R.string.agent_timestamps, date(profile.info.createdAt), date(profile.updatedAt))
      } else if (progress.isVisible) {
        body.removeAllViews()
      }
      for ((operation, button) in buttons) {
        button.loading = state.working == operation
        button.isEnabled = null == state.working
      }
    }
    watch(presenter.credentials) { value ->
      if (isCurrentPage()) {
        presentCredentials(value)
        presenter.displayed(value)
      }
    }
    watch(presenter.events) { result ->
      if (isCurrentPage()) {
        when (result) {
          is AdminResult.Notice -> notice(getString(result.message))
          AdminResult.Deleted   -> this@AgentAdminActivity.finish()
        }
      }
    }
    val title = if (0 == id) R.string.agent_create else R.string.agent_manage
    column()
      .apply {
        this.put(top(caption(title), {
          if (!interceptBack()) {
            back()
          }
        }))
        this.grow(container)
      }
  }

  private fun date(value: Long) = java.text.DateFormat.getDateTimeInstance()
    .format(java.util.Date(value))

  private fun input(title: Int, initial: String = "", multi: Boolean = false, hint: Int = title): EditText {
    body.put(host.label(host.caption(title), 14, host.colors.primary, true), gap = 16)
    return body.put(host.field(hint)
      .apply {
        if (multi) {
          this.isSingleLine = false
          this.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
          this.minLines = 2
          this.maxLines = 8
          this.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NONE
          this.gravity = Gravity.TOP or Gravity.START
        }
        this.setText(initial)
      }, gap = 6)
  }

  private fun toggle(title: Int, checked: Boolean) = body.put(SwitchCompat(host)
    .apply {
      this.setText(title)
      this.isChecked = checked
      this.minHeight = 52.dpi
      this.textSize = 16f
      this.setTextColor(host.colors.onSurface)
    }, gap = 6)

  private fun submit(op: AgentOperation, title: Int, block: () -> Unit) {
    val click: () -> Unit = {
      host.currentFocus?.hideIme()
      if (isCurrentPage()) {
        block()
      }
    }
    val button = host.progressButton(title, click)
    if (AgentOperation.DELETE == op) {
      button.destructive()
      button.press(host.colors.errorContainer, 24, click)
    }
    buttons[op] = body.put(button, gap = 16)
  }

  private fun invalid(control: EditText, message: Int) {
    control.requestFocus()
    control.error = host.getString(message)
  }

  private fun createForm() {
    val username = input(R.string.agent_username)
    val name = input(R.string.agent_name)
    val signature = input(R.string.agent_signature, multi = true)
    body.put(host.label(host.caption(R.string.agent_one_time), 14, host.colors.secondary), gap = 16)
    submit(AgentOperation.CREATE, R.string.agent_create) {
      val handle = username.text.toString()
        .trim()
        .removePrefix("@")
      val display = name.text.toString()
        .trim()
      val bio = signature.text.toString()
        .trim()
      when {
        AgentInputs.length(handle) !in 5..32  -> invalid(username, R.string.agent_username_rule)
        AgentInputs.length(display) !in 1..64 -> invalid(name, R.string.agent_name_rule)
        256 < AgentInputs.length(bio)         -> invalid(signature, R.string.agent_bio_rule)
        else                                  -> presenter.create(handle, display, bio)
      }
    }
  }

  private fun editForm(profile: OwnedAgent) = with(host) {
    val agent = profile.info
    body.put(entry(agent.nickname, agent.username.asHandle(), avatar(agent.nickname, agent.avatarURL, 48)))
    if (agent.signature.isNotBlank()) {
      body.put(label(agent.signature, 14, colors.secondary))
    }
    updated = body.put(label(size = 12, color = colors.secondary), gap = 8)
    configuration(profile)
    miniAppForm(profile)
    body.put(section(caption(R.string.agent_credentials)), gap = 20)
    prefix = body.put(label(size = 14))
    submit(AgentOperation.TOKEN, R.string.agent_reset_token) {
      confirm(R.string.agent_reset_token, getString(R.string.agent_reset_note)) { presenter.regenerate(true) }
    }
    secretPrefix = body.put(label(size = 14), gap = 18)
    submit(AgentOperation.SECRET, R.string.agent_reset_secret) {
      confirm(R.string.agent_reset_secret, getString(R.string.agent_reset_note)) { presenter.regenerate(false) }
    }
    submit(AgentOperation.DELETE, R.string.agent_delete) {
      confirm(R.string.agent_delete, getString(R.string.agent_delete_note, agent.nickname), presenter::delete)
    }
  }

  private fun configuration(profile: OwnedAgent) = with(host) {
    val visible = toggle(R.string.agent_public, profile.isPublic)
    val ips = input(R.string.agent_allowed_ips, profile.allowedIPs.joinToString("\n"), true, R.string.agent_ips_hint)
    val initialCommands = profile.info.commands.joinToString("\n") { getString(R.string.agent_command_line, it.command, it.description) }
    val commands = input(
      R.string.agent_commands,
      initialCommands,
      true,
      R.string.agent_commands_hint
    )
    body.put(section(caption(R.string.agent_delivery)), gap = 16)
    val modes = RadioGroup(host)
    val values = listOf(
      AgentDelivery.OFF to R.string.agent_delivery_off,
      AgentDelivery.WEBSOCKET to R.string.agent_websocket,
      AgentDelivery.WEBHOOK to R.string.agent_webhook
    )
    val ids = values.associate { (mode, text) ->
      val choice = RadioButton(host)
        .apply {
          this.id = View.generateViewId()
          this.setText(text)
          this.textSize = 16f
          this.minHeight = 48.dpi
          this.setTextColor(colors.onSurface)
        }
      modes.addView(choice)
      choice.id to mode
    }
    body.put(modes)
    val webhook = body.put(field(R.string.agent_https_hint), gap = 6)
    val hint = body.put(label(caption(R.string.agent_webhook_keep), 14, colors.secondary), gap = 6)
    webhook.isSaveEnabled = false
    modes.setOnCheckedChangeListener { _, value ->
      webhook.isVisible = AgentDelivery.WEBHOOK == ids[value]
      hint.isVisible = webhook.isVisible
    }
    modes.check(ids.entries.first { profile.delivery == it.value }.key)
    submit(AgentOperation.CONFIGURE, R.string.agent_save_config) {
      val addresses = AgentInputs.values(ips.text.toString())
        .distinct()
      val lines = commands.text.toString()
      val parsed = if (lines == initialCommands) profile.info.commands else AgentInputs.commands(lines)
      val mode = ids.getValue(modes.checkedRadioButtonId)
      val url = webhook.text.toString()
        .trim()
        .takeIf { AgentDelivery.WEBHOOK == mode && it.isNotEmpty() }
      when {
        50 < addresses.size || !addresses.all(AgentInputs::validIP) -> invalid(ips, R.string.agent_ips_rule)
        null == parsed                                               -> invalid(commands, R.string.agent_commands_rule)
        null != url && !AgentInputs.https(url)                       -> invalid(webhook, R.string.agent_https_hint)
        AgentDelivery.WEBHOOK == mode && mode != presenter.state.value.profile?.delivery && null == url ->
          invalid(webhook, R.string.agent_https_hint)
        else -> {
          presenter.configure(AgentConfiguration(visible.isChecked, addresses, parsed, mode, url))
          if (AgentDelivery.WEBHOOK != mode) {
            webhook.text.clear()
          }
        }
      }
    }
  }

  private fun miniAppForm(profile: OwnedAgent) = with(host) {
    val agent = profile.info
    body.put(section(caption(R.string.agent_mini)), gap = 20)
    val enable = toggle(R.string.agent_mini_enabled, agent.miniAppEnabled)
    val address = input(R.string.agent_mini_address, agent.miniAppURL, hint = R.string.agent_https_hint)
    val origins = input(R.string.agent_origins, profile.origins.joinToString("\n"), true, R.string.agent_origins_hint)
    val clipboard = toggle(R.string.agent_clipboard, 0 != (agent.miniAppPermissions and 1))
    val scan = toggle(R.string.agent_scan, 0 != (agent.miniAppPermissions and 2))
    submit(AgentOperation.MINI_APP, R.string.agent_save_mini) {
      val url = address.text.toString()
        .trim()
      val allowed = AgentInputs.values(origins.text.toString())
        .map { it.removeSuffix("/") }
        .distinct()
      val permissions = AgentInputs.permissions(agent.miniAppPermissions, clipboard.isChecked, scan.isChecked)
      when {
        (enable.isChecked || url.isNotEmpty()) && !AgentInputs.https(url) -> invalid(address, R.string.agent_https_hint)
        !allowed.all { AgentInputs.https(it, true) }                       -> invalid(origins, R.string.agent_origins_rule)
        else                                                               -> presenter.setMiniApp(AgentMiniApp(enable.isChecked, url, allowed, permissions))
      }
    }
  }

  private fun presentCredentials(values: AgentCredentials) = with(host) {
    showingCredentials = true
    val content = column()
      .apply { this.pad(20, 12) }
    content.put(label(caption(R.string.agent_one_time), 14, colors.secondary))
    fun credential(name: Int, value: String?) {
      if (value.isNullOrBlank()) {
        return
      }
      content.put(section(caption(name)))
      content.put(label(value, 14))
      content.put(action(caption(R.string.chat_action_copy)) {
        val data = ClipData.newPlainText(getString(name), value)
        if (33 <= Build.VERSION.SDK_INT) {
          data.description.extras = PersistableBundle()
            .apply { this.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        getSystemService(ClipboardManager::class.java)
          .setPrimaryClip(data)
      })
    }
    credential(R.string.agent_token, values.token)
    credential(R.string.agent_secret, values.secretKey)
    val dialog = show(
      AlertDialog.Builder(host)
        .setTitle(R.string.agent_credentials)
        .setView(scroll(content))
        .setCancelable(false)
        .setPositiveButton(R.string.agent_stored) { _, _ ->
          if (0 == this@AgentAdminActivity.id && isCurrentPage()) {
            this@AgentAdminActivity.finish()
          }
        }
    )
    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    dialog.setOnDismissListener {
      content.removeAllViews()
      showingCredentials = false
    }
  }

  override fun interceptBack(): Boolean {
    val operation = presenter.state.value.working
    return showingCredentials || presenter.awaitingDisplay || (null != operation && AgentOperation.LOAD != operation)
  }
}
