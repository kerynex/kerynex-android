package io.github.kerynex.android.modules.profile

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.appcompat.widget.SwitchCompat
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
  private val initialContact: ContactData? = null,
  private val updated: (ContactData) -> Unit = {}
) : BaseActivity(Routes.userProfileRoute(userId)) {
  constructor(user: ContactData) : this(user.userId, user.displayName(), user.avatarURL, user)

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
    fun displayName() = name.text.ifBlank { getString(R.string.profile_unknown_user) }
    val controls = UserProfileActions(
      host,
      message = { conversationId ->
        val chat = Routes.chatRoute(conversationId.toString())
        if (host.hasPreviousRoute(chat)) {
          back()
        } else {
          open(chat)
        }
      },
      mute = presenter::setMuted,
      block = { blocked ->
        if (blocked) {
          confirm(R.string.profile_block, getString(R.string.profile_block_confirm, displayName())) {
            presenter.setBlocked(true)
          }
        } else {
          presenter.setBlocked(false)
        }
      },
      remove = {
        confirm(R.string.profile_delete_friend, getString(R.string.profile_delete_friend_confirm, displayName()), presenter::deleteContact)
      }
    )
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
      val user = state.user ?: initialContact
      controls.render(state)
      loading.isVisible = state.busy || null == user && !state.failed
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
      if (state.actionFailed) {
        notice(getString(R.string.request_error))
        presenter.clearActionFailure()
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
            put(controls.root)
            put(loading, 36.dpi, 36.dpi, gap = 24)
            put(retry, gap = 20)
          }))
      }
  }
}

internal class UserProfileActions(
  context: Context,
  message: (Long) -> Unit,
  mute: (Boolean) -> Unit,
  block: (Boolean) -> Unit,
  remove: () -> Unit
) {
  private var state = UserProfileState()
  private val send = context.action(context.caption(R.string.profile_message), primary = true) {
    state.conversationId?.let(message)
  }
  private val quiet = SwitchCompat(context)
    .apply {
      val title = context.caption(R.string.profile_mute)
      setTag(R.id.localized_text, title)
      this.text = title
      this.textSize = 16f
      this.switchPadding = 12.dpi
      this.minHeight = 56.dpi
      this.background = context.box(context.colors.surface, 18)
      setTextColor(context.colors.onSurface)
      pad(16, 8)
      setOnCheckedChangeListener { _, checked ->
        if (!state.busy && null != state.muted && state.muted != checked) {
          mute(checked)
        }
      }
    }
  private val blockUser = context.action(context.caption(R.string.profile_block)) {
    state.blocked?.let { block(!it) }
  }
  private val delete = context.action(context.caption(R.string.profile_delete_friend), click = remove)
    .apply { setTextColor(context.colors.error) }
  val root = context.column()
    .apply {
      put(send, gap = 24)
      put(quiet, gap = 12)
      put(blockUser, gap = 12)
      put(delete)
    }

  fun render(value: UserProfileState) {
    state = value
    val peer = null != value.conversationId
    val friend = peer && value.isContact
    val blocked = value.blocked
    send.run {
      isVisible = friend && null != blocked && !blocked
      isEnabled = !value.busy
    }
    quiet.run {
      isVisible = friend && null != value.muted
      isEnabled = !value.busy
      // Keep the user's gesture in place until the result confirms it or rolls it back.
      if (!value.busy) {
        isChecked = value.muted ?: false
      }
    }
    blockUser.run {
      isVisible = peer && null != blocked
      isEnabled = !value.busy
      val title = context.caption(if (blocked ?: false) R.string.blocked_users_unblock else R.string.profile_block)
      setTag(R.id.localized_text, title)
      text = title
    }
    delete.run {
      isVisible = friend
      isEnabled = !value.busy
      alpha = if (value.busy) 0.5f else 1f
    }
  }
}
