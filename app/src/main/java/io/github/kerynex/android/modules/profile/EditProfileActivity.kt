package io.github.kerynex.android.modules.profile

import android.view.View
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*

internal class EditProfileActivity : Page(Routes.EDIT_PROFILE) {
  override fun body(): View = with(host) {
    val presenter = own(providers.editProfile.get())
    val name = field(R.string.edit_profile_nickname)
    val signature = field(R.string.edit_profile_signature)
    val username = field(R.string.edit_profile_username)
    val save = action(getString(R.string.save), true) {
      presenter.setNickname(name.text.toString())
      presenter.setSignature(signature.text.toString())
      presenter.setUsername(username.text.toString())
      presenter.save()
    }
    watch(presenter.uiState) { state ->
      if (!name.hasFocus()) {
        name.setText(state.nickname)
      }
      if (!signature.hasFocus()) {
        signature.setText(state.signature)
      }
      username.isEnabled = state.canChangeUsername
      username.setText(state.username)
      save.isEnabled = !state.isSaving
      notice(state.error)
      if (state.saved) {
        save.post { if (lifetime.isActive) { back() } }
      }
    }
    column().apply {
      put(top(getString(R.string.edit_profile_title), ::back))
      grow(scroll(column().apply {
        pad(18, 14)
        put(name)
        put(signature, gap = 12)
        put(username, gap = 12)
        put(label(getString(R.string.edit_profile_username_locked), 13, colors.secondary), gap = 8)
        put(save, gap = 18)
      }))
    }
  }
}
