package io.github.kerynex.android.modules.settings

import android.view.View
import io.github.kerynex.android.BuildConfig
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*

internal class SettingsActivity : BaseActivity(Routes.SETTINGS) {
  override fun onCreateView(): View = with(host) {
    val presenter = own(providers.accountSecurity.get())
    val logout = action(caption(R.string.settings_logout)) {
      confirm(R.string.settings_logout_title, getString(R.string.settings_logout_message)) { presenter.logout(false) }
    }
    watch(presenter.uiState) { state ->
      logout.isEnabled = !state.isSaving
      state.error?.let { notice(getString(it)) }
      if (state.loggedOut) {
        logout.post { if (lifetime.isActive) { authenticate(false) } }
      }
    }
    column()
      .apply {
        this.put(top(caption(R.string.settings_title), ::back))
        this.grow(items()
          .apply {
            val rows = listOf(
              Triple(R.string.settings_account, R.string.settings_account_desc, Routes.ACCOUNT_SECURITY),
              Triple(R.string.devices_title, R.string.settings_devices_desc, Routes.DEVICES),
              Triple(R.string.settings_notifications, R.string.settings_notifications_desc, Routes.NOTIFICATION_SETTINGS),
              Triple(R.string.settings_privacy, R.string.settings_privacy_desc, Routes.BLOCKED_USERS),
              Triple(R.string.settings_language, R.string.settings_language_desc, Routes.LANGUAGE_SETTINGS),
              Triple(R.string.cache_title, R.string.cache_desc, Routes.CACHE),
              Triple(R.string.settings_about, R.string.settings_about_desc, Routes.ABOUT)
            )
            this.showRows(rows.map { (title, subtitle, route) ->
              ListRow(route, title) {
                val detail = if (Routes.ABOUT == route) getString(subtitle, BuildConfig.VERSION_NAME) else getString(subtitle)
                entry(getString(title), detail) { open(route) }
              }
            })
          })
        this.put(logout, gap = 12)
          .setTextColor(colors.error)
      }
  }
}
