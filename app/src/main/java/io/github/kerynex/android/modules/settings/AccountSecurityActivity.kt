package io.github.kerynex.android.modules.settings

import android.text.InputType
import android.view.View
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*

internal class AccountSecurityActivity : BaseActivity(Routes.ACCOUNT_SECURITY) {
  override fun onCreateView(): View = with(host) {
    val presenter = own(providers.accountSecurity.get())
    val kind = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    val current = field(R.string.account_current_password, kind)
    val password = field(R.string.account_new_password, kind)
    val confirmation = field(R.string.account_confirm_password, kind)
    val status = label()
    val change = progressButton(R.string.account_change_password) {
      presenter.changePassword(current.text.toString(), password.text.toString(), confirmation.text.toString())
    }
    val form = column()
      .apply {
        this.pad(18, 12)
        this.put(current)
        this.put(password, gap = 12)
        this.put(confirmation, gap = 12)
        this.put(change, gap = 18)
        this.put(action(caption(R.string.account_setup_password)) {
          presenter.setupPassword(password.text.toString(), confirmation.text.toString())
        })
        this.put(status)
        this.put(action(caption(R.string.account_logout_all)) {
          confirm(R.string.account_logout_all, getString(R.string.settings_logout_message)) { presenter.logout(true) }
        }, gap = 22)
      }
    watch(presenter.uiState) { state ->
      change.loading = state.isSaving
      status.text = (state.error ?: state.message)?.let { getString(it) }
        .orEmpty()
      status.setTextColor(if (null != state.error) colors.error else colors.primary)
      for (index in 0 until form.childCount) {
        form.getChildAt(index).isEnabled = !state.isSaving
      }
      if (state.loggedOut) {
        form.post { if (lifetime.isActive) { authenticate(false) } }
      }
    }
    column()
      .apply {
        this.put(top(caption(R.string.account_security_title), ::back))
        this.grow(scrollForm(form))
      }
  }
}
