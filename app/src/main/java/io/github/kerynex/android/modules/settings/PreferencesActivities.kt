package io.github.kerynex.android.modules.settings

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.core.app.LocaleManagerCompat
import androidx.lifecycle.lifecycleScope
import io.github.kerynex.android.util.LocaleManager
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import android.view.View
import android.widget.*
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*

internal fun Context.languagePreview(tag: String): Context {
  val tags = if (LocaleManager.SYSTEM == tag) {
    LocaleManagerCompat.getSystemLocales(this)
      .toLanguageTags()
  } else {
    tag
  }
  return createConfigurationContext(Configuration()
    .apply { this.setLocales(LocaleList.forLanguageTags(tags)) })
}

internal class LanguageSettingsActivity : BaseActivity(Routes.LANGUAGE_SETTINGS) {
  private var closing = false

  override fun onCreateView(): View = with(host) {
    val presenter = own(providers.languageSettings.get())
    val list = items()
    watch(presenter.selectedLocale) { selected ->
      list.showRows(languageOptions.map { (tag, name) ->
        ListRow(tag, selected == tag) {
          val radio = RadioButton(host)
            .apply {
              this.isClickable = false
              this.isFocusable = false
              this.isChecked = selected == tag
            }
          entry(caption(name), suffix = radio) {
            if (!closing && isCurrentPage()) {
              closing = true
              if (tag == selected) {
                this@LanguageSettingsActivity.finish()
              } else {
                val launcher = host
                launcher.previewLanguage(languagePreview(tag), tag)
                finishThen {
                  val request = presenter.applyAfterReturn(tag)
                  launcher.lifecycleScope.launch {
                    if (!request.await()) {
                      launcher.finishLanguageChange()
                      launcher.notice(launcher.getString(R.string.language_change_error))
                    }
                  }
                }
              }
            }
          }
        }
      })
    }
    column()
      .apply {
        this.put(top(caption(R.string.language_settings_title), ::back))
        this.grow(list)
      }
  }
}

internal fun Context.pushNote(configured: Boolean) = column()
  .apply {
    this.pad(16, 12)
    this.put(label(caption(R.string.push_offline_title), bold = true))
    this.put(label(getString(if (configured) R.string.push_requires_service else R.string.push_not_configured), 14, colors.secondary), gap = 6)
  }

internal class NotificationSettingsActivity : BaseActivity(Routes.NOTIFICATION_SETTINGS) {
  override fun onCreateView(): View = with(host) {
    val presenter = own(providers.notificationSettings.get())
    val configured = client.get().pushConfigured
    val body = items()
    val options = mutableListOf<ListRow>()
    fun option(name: Int, value: (AppSettings) -> Boolean, toggle: (Boolean) -> Unit, description: Int? = null) {
      val button = androidx.appcompat.widget.SwitchCompat(host)
      button.contentDescription = getString(name)
      options.add(ListRow(name.toString(), name) {
        (button.parent as? android.view.ViewGroup)?.removeView(button)
        entry(caption(name), description?.let { caption(it) } ?: "", suffix = button) { button.performClick() }
      })
      watch(presenter.settings.map { value(it) }
        .distinctUntilChanged()) { checked ->
        button.setOnCheckedChangeListener(null)
        button.isChecked = checked
        button.setOnCheckedChangeListener { _, enabled -> toggle(enabled) }
      }
    }
    option(R.string.notification_settings_alerts, AppSettings::notificationAlerts, presenter::setAlertsEnabled, R.string.notification_settings_alerts_desc)
    option(R.string.notification_settings_sound, AppSettings::notificationSound, presenter::setSoundEnabled, R.string.notification_settings_sound_desc)
    option(R.string.notification_preview_setting, AppSettings::notificationPreview, presenter::setPreview, R.string.notification_preview_desc)
    option(R.string.notification_friends_setting, AppSettings::notificationFriends, presenter::setFriends)
    option(R.string.notification_reactions_setting, AppSettings::notificationReactions, presenter::setReactions)
    val api = providers.activity.get()
    val session = api.session()
    if (session != null) {
      val typing = androidx.appcompat.widget.SwitchCompat(host)
      val read = androidx.appcompat.widget.SwitchCompat(host)
      fun save(t: Boolean? = null, r: Boolean? = null) {
        typing.isEnabled = false
        read.isEnabled = false
        lifetime.launch {
          val state = runCatching { api.settings(session, t, r) }.getOrNull()
          if (state != null) {
            typing.isChecked = state.typing
            read.isChecked = state.read
          } else {
            if (t != null) typing.isChecked = !t
            if (r != null) read.isChecked = !r
            notice(getString(R.string.request_error))
          }
          typing.isEnabled = state != null || t != null || r != null
          read.isEnabled = typing.isEnabled
        }
      }
      typing.setOnClickListener { save(t = typing.isChecked) }
      read.setOnClickListener { save(r = read.isChecked) }
      for ((name, button) in listOf(R.string.activity_share_typing to typing, R.string.activity_share_read to read)) {
        button.contentDescription = getString(name)
        options.add(ListRow(name.toString(), name) {
          (button.parent as? android.view.ViewGroup)?.removeView(button)
          entry(caption(name), suffix = button) { if (button.isEnabled) button.performClick() }
        })
      }
      save()
    }
    body.showRows(options)
    val note = pushNote(configured)
    watch(client.get().features) { note.isVisible = !(it?.push ?: false) || !configured }
    column()
      .apply {
        this.put(top(caption(R.string.notification_settings_title), ::back))
        this.grow(body)
        this.put(note)
      }
  }
}

internal class BlockedUsersActivity : BaseActivity(Routes.BLOCKED_USERS) {
  override fun onCreateView(): View = with(host) {
    val presenter = own(providers.blockedUsers.get())
    val rows = RowsAdapter()
    val list = items()
      .apply {
        this.adapter = rows
        this.showLoading(true)
      }
    watch(presenter.uiState) { state ->
      if (state.failed) {
        list.emptyState(R.drawable.ic_ms_block, R.string.request_error, R.string.retry, action = presenter::loadBlockedUsers)
      } else if (!state.isLoading && state.users.isEmpty()) {
        list.emptyState(R.drawable.ic_ms_block, R.string.blocked_users_empty)
      }
      if (state.users.isNotEmpty() || rows.currentList.isNotEmpty()) {
        rows.submitList(state.users.map { user ->
          ListRow(user.userId.toString(), user) {
            val title = user.nickname.ifBlank { user.username.ifBlank { getString(R.string.chat_user_fallback, user.userId) } }
            val label = if (user.retry) R.string.retry else R.string.blocked_users_unblock
            val unblock = action(caption(label)) { presenter.unblock(user.userId) }
            unblock.isEnabled = !user.unblocking
            entry(title, if (title == user.username) "" else user.username, suffix = unblock)
          }
        })
      }
      list.showLoading(state.isLoading)
    }
    column()
      .apply {
        this.put(top(caption(R.string.blocked_users_title), ::back))
        this.grow(list)
      }
  }
}
