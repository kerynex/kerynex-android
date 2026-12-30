package io.github.kerynex.android.modules.settings

import android.text.InputType
import android.view.View
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*

internal class AccountSecurityActivity : Page(Routes.ACCOUNT_SECURITY) {
  override fun body(): View = with(host) {
    val presenter = own(providers.accountSecurity.get())
    val kind = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    val current = field(R.string.account_current_password, kind)
    val password = field(R.string.account_new_password, kind)
    val confirmation = field(R.string.account_confirm_password, kind)
    val status = label()
    val form = column().apply {
      pad(18, 12)
      put(current)
      put(password, gap = 12)
      put(confirmation, gap = 12)
      put(action(getString(R.string.account_change_password), true) {
        presenter.changePassword(current.text.toString(), password.text.toString(), confirmation.text.toString())
      }, gap = 18)
      put(action(getString(R.string.account_setup_password)) {
        presenter.setupPassword(password.text.toString(), confirmation.text.toString())
      })
      put(status)
      put(action(getString(R.string.account_logout_all)) {
        confirm(R.string.account_logout_all, getString(R.string.settings_logout_message)) { presenter.logout(true) }
      }, gap = 22)
    }
    watch(presenter.uiState) { state ->
      status.text = state.error ?: state.message.orEmpty()
      status.setTextColor(if (null != state.error) colors.error else colors.primary)
      for (index in 0 until form.childCount) {
        form.getChildAt(index).isEnabled = !state.isSaving
      }
      if (state.loggedOut) {
        form.post { if (lifetime.isActive) { authenticate(false) } }
      }
    }
    column().apply {
      put(top(getString(R.string.account_security_title), ::back))
      grow(scroll(form))
    }
  }
}

internal class DevicesActivity : Page(Routes.DEVICES) {
  override fun body(): View = with(host) {
    val presenter = own(providers.devices.get())
    val list = items()
    watch(presenter.uiState) { state ->
      list.showRows(buildList {
        if (state.devices.isEmpty() || state.failed) {
          add(ListRow("empty", state) {
            action(getString(when {
              state.isLoading -> R.string.loading
              state.failed    -> R.string.devices_failed
              else            -> R.string.devices_empty
            }), click = presenter::loadDevices)
          })
        }
        state.devices.forEach { device ->
          add(ListRow(device.sessionId, device) {
            val name = device.deviceName.ifBlank { device.deviceModel }
            val end = if (device.isCurrent) {
              label(getString(R.string.devices_current), 13, colors.primary)
            } else {
              action(getString(R.string.devices_remove_action)) {
                confirm(R.string.devices_remove_title, getString(R.string.devices_remove_message, name)) { presenter.removeDevice(device) }
              }
            }
            entry(name, device.osVersion + " · " + device.appVersion, suffix = end)
          })
        }
      })
    }
    column().apply {
      put(top(getString(R.string.devices_title), ::back))
      grow(list)
    }
  }
}
