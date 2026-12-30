package io.github.kerynex.android.modules.settings

import android.content.Context
import android.view.View
import android.widget.*
import androidx.core.view.isVisible
import com.google.firebase.FirebaseApp
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*

internal class LanguageSettingsActivity : Page(Routes.LANGUAGE_SETTINGS) {
  override fun body(): View = with(host) {
    val presenter = own(providers.languageSettings.get())
    val options = listOf("system" to R.string.language_system, "en" to R.string.language_en, "zh-CN" to R.string.language_zh)
    column().apply {
      put(top(getString(R.string.language_settings_title), ::back))
      options.forEach { (tag, name) ->
        val radio = RadioButton(host).apply { this.isClickable = false }
        put(entry(getString(name), suffix = radio) { presenter.setLocale(tag) })
        watch(presenter.selectedLocale) { radio.isChecked = it == tag }
      }
    }
  }
}

internal fun Context.pushNote(configured: Boolean) = column().apply {
  pad(16, 12)
  put(label(getString(R.string.push_offline_title), bold = true))
  put(label(getString(if (configured) R.string.push_requires_service else R.string.push_not_configured), 14, colors.secondary), gap = 6)
}

internal class NotificationSettingsActivity : Page(Routes.NOTIFICATION_SETTINGS) {
  override fun body(): View = with(host) {
    val presenter = own(providers.notificationSettings.get())
    val configured = FirebaseApp.getApps(host).any { FirebaseApp.DEFAULT_APP_NAME == it.name }
    val body = column()
    fun option(name: Int, value: (AppSettings) -> Boolean, toggle: (Boolean) -> Unit, description: Int? = null) {
      val button = androidx.appcompat.widget.SwitchCompat(host)
      button.contentDescription = getString(name)
      body.put(entry(getString(name), description?.let { getString(it) }.orEmpty(), suffix = button) { button.performClick() })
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
    val note = body.put(pushNote(configured))
    watch(client.get().features) { note.isVisible = !(it?.push ?: false) || !configured }
    column().apply {
      put(top(getString(R.string.notification_settings_title), ::back))
      grow(scroll(body))
    }
  }
}

internal class BlockedUsersActivity : Page(Routes.BLOCKED_USERS) {
  override fun body(): View = with(host) {
    val presenter = own(providers.blockedUsers.get())
    val list = items()
    watch(presenter.uiState) { state ->
      list.showRows(buildList {
        if (state.users.isEmpty()) {
          add(ListRow("empty", state.isLoading) { section(getString(if (state.isLoading) R.string.loading else R.string.blocked_users_empty)) })
        }
        state.users.forEach { user ->
          add(ListRow(user.userId.toString(), user) {
            entry(user.nickname, user.username, suffix = action(getString(R.string.blocked_users_unblock)) { presenter.unblock(user.userId) })
          })
        }
      })
    }
    column().apply {
      put(top(getString(R.string.blocked_users_title), ::back))
      grow(list)
    }
  }
}
