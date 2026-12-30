package io.github.kerynex.android.modules.profile

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal class UserProfileActivity(
  private val userId: Int,
  private val initialName: String = "",
  private val initialURL: String? = null,
  private val updated: (ContactData) -> Unit = {}
) : BaseActivity(Routes.userProfileRoute(userId)) {
  private val presenter by lazy { own(providers.userProfile.get()) }

  override fun onCreateView(): View = with(host) {
    val face = FrameLayout(host)
    sharedElement = face
    var imageURL = initialURL
    var imageName = initialName
    face.addView(avatar(initialName, initialURL, 108))
    val name = label(initialName, 22, bold = true)
      .center()
    val alias = label(size = 16, color = colors.secondary)
      .center()
    val username = label(size = 18)
    val signature = label(size = 18)
    val signatureTitle = label(caption(R.string.edit_profile_signature), 14, colors.secondary)
    val details = column()
      .apply {
        this.background = box(colors.surface, 18)
        pad(18, 18)
        put(label(caption(R.string.edit_profile_username), 14, colors.secondary))
        put(username, gap = 6)
        put(signatureTitle, gap = 20)
        put(signature, gap = 6)
      }
    val loading = ProgressBar(host)
    val retry = column()
      .apply {
        put(label(caption(R.string.profile_load_failed), color = colors.onSurfaceVariant)
          .center())
        put(action(caption(R.string.retry)) { presenter.load(userId) }, gap = 4)
      }
    watch(presenter.uiState) { state ->
      val user = state.user
      loading.isVisible = null == user && !state.failed
      retry.isVisible = state.failed
      details.isVisible = null != user
      alias.isVisible = !user?.alias.isNullOrBlank()
      if (null != user) {
        val nickname = user.nickname.ifBlank { user.username.ifBlank { getString(R.string.profile_unknown_user) } }
        name.text = nickname
        alias.text = user.alias?.let { getString(R.string.profile_alias, it) }
        username.text = user.username.ifBlank { getString(R.string.profile_username_missing) }
        signature.text = user.signature
        signature.isVisible = user.signature.isNotBlank()
        signatureTitle.isVisible = signature.isVisible
        if (imageURL != user.avatarURL || imageName != nickname && user.avatarURL.isBlank()) {
          imageURL = user.avatarURL
          imageName = nickname
          face.removeAllViews()
          face.addView(avatar(nickname, imageURL, 108))
        }
        updated(user)
      }
    }
    presenter.load(userId)
    column()
      .apply {
        put(top(caption(R.string.user_profile_title), ::back))
        grow(scroll(column()
          .apply {
            this.gravity = Gravity.CENTER_HORIZONTAL
            pad(18, 24)
            put(face, 108.dpi, 108.dpi)
            put(name, gap = 14)
            put(alias, gap = 6)
            put(details, gap = 24)
            put(loading, 36.dpi, 36.dpi, gap = 24)
            put(retry, gap = 20)
          }))
      }
  }
}
