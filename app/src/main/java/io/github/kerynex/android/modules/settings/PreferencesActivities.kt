package io.github.kerynex.android.modules.settings

import android.content.Context
import android.view.View
import android.widget.*
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*

internal class LanguageSettingsActivity : BaseActivity(Routes.LANGUAGE_SETTINGS) {
  override fun onCreateView(): View = with(host) {
    val presenter = own(providers.languageSettings.get())
    val options = listOf("system" to R.string.language_system, "en" to R.string.language_en, "zh-CN" to R.string.language_zh)
    column()
      .apply {
        this.put(top(caption(R.string.language_settings_title), ::back))
        val list = this.grow(items())
        this@LanguageSettingsActivity.watch(presenter.selectedLocale) { selected ->
          list.showRows(options.map { (tag, name) ->
            ListRow(tag, selected) {
              val radio = RadioButton(host)
                .apply {
                  this.isClickable = false
                  this.isChecked = selected == tag
                }
              entry(caption(name), suffix = radio) { presenter.setLocale(tag) }
            }
          })
        }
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
      watch(presenter.settings) { state ->
        button.setOnCheckedChangeListener(null)
        button.isChecked = value(state)
        button.setOnCheckedChangeListener { _, checked -> toggle(checked) }
      }
    }
    option(R.string.notification_settings_alerts, AppSettings::notificationAlerts, presenter::setAlertsEnabled, R.string.notification_settings_alerts_desc)
    option(R.string.notification_settings_sound, AppSettings::notificationSound, presenter::setSoundEnabled, R.string.notification_settings_sound_desc)
    option(R.string.notification_preview_setting, AppSettings::notificationPreview, presenter::setPreview)
    option(R.string.notification_friends_setting, AppSettings::notificationFriends, presenter::setFriends)
    option(R.string.notification_reactions_setting, AppSettings::notificationReactions, presenter::setReactions)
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
    val list = items()
    watch(presenter.uiState) { state ->
      list.showRows(buildList {
        if (state.users.isEmpty()) {
          list.emptyState(R.drawable.ic_ms_block, if (state.isLoading) R.string.loading else R.string.blocked_users_empty)
        }
        state.users.forEach { user ->
          add(ListRow(user.userId.toString(), user) {
            entry(user.nickname, user.username, suffix = action(caption(R.string.blocked_users_unblock)) { presenter.unblock(user.userId) })
          })
        }
      })
    }
    column()
      .apply {
        this.put(top(caption(R.string.blocked_users_title), ::back))
        this.grow(list)
      }
  }
}
