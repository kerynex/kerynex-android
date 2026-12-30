package io.github.kerynex.android.modules.settings

import android.view.View
import io.github.kerynex.android.BuildConfig
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*

internal class SettingsActivity : Page(Routes.SETTINGS) {
  override fun body(): View = with(host) {
    val presenter = own(providers.accountSecurity.get())
    val logout = action(getString(R.string.settings_logout)) {
      confirm(R.string.settings_logout_title, getString(R.string.settings_logout_message)) { presenter.logout(false) }
    }
    watch(presenter.uiState) { state ->
      logout.isEnabled = !state.isSaving
      notice(state.error)
      if (state.loggedOut) {
        logout.post { if (lifetime.isActive) { authenticate(false) } }
      }
    }
    column().apply {
      put(top(getString(R.string.settings_title), ::back))
      grow(scroll(column().apply {
        put(entry(getString(R.string.settings_account), getString(R.string.settings_account_desc)) { open(Routes.ACCOUNT_SECURITY) })
        put(entry(getString(R.string.devices_title), getString(R.string.settings_devices_desc)) { open(Routes.DEVICES) })
        put(entry(getString(R.string.settings_notifications), getString(R.string.settings_notifications_desc)) { open(Routes.NOTIFICATION_SETTINGS) })
        put(entry(getString(R.string.settings_privacy), getString(R.string.settings_privacy_desc)) { open(Routes.BLOCKED_USERS) })
        put(entry(getString(R.string.settings_language), getString(R.string.settings_language_desc)) { open(Routes.LANGUAGE_SETTINGS) })
        put(entry(getString(R.string.settings_about), getString(R.string.settings_about_desc, BuildConfig.VERSION_NAME)) { open(Routes.ABOUT) })
        put(logout, gap = 24).setTextColor(colors.error)
      }))
    }
  }
}
