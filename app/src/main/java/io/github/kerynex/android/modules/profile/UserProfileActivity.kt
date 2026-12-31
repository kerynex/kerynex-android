package io.github.kerynex.android.modules.profile

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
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
  constructor(user: ContactData) : this(user.userId, user.nickname.ifBlank { user.displayName() }, user.avatarURL, user)

  private val presenter by lazy { own(providers.userProfile.get()) }

  override fun onCreateView(): View = with(host) {
    val face = FrameLayout(host)
    sharedElement = face
    var imageURL = initialURL
    var imageName = initialName
    face.bindProfilePhoto(initialName, initialURL, 108) { presentActivity(it) }
    val name = label(initialName, 22, bold = true)
      .center()
    val alias = label(size = 16, color = colors.secondary)
      .center()
    val signature = label(size = 16, color = colors.onSurfaceVariant).center()
    val username = label(size = 16, color = colors.primary).center()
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
      editAlias = {
        if (isCurrentPage()) {
          val aliasBefore = (presenter.uiState.value.user ?: initialContact)?.alias.orEmpty()
          contactEditor(
            present = this@UserProfileActivity::show,
            title = getString(R.string.profile_edit_alias),
            hint = R.string.profile_alias_hint,
            maximum = 64,
            initial = aliasBefore,
            positive = R.string.save
          ) { text ->
            if (isCurrentPage()) {
              presenter.setAlias(text)
            }
          }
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
    val loading = ProgressBar(host)
    val retry = column()
      .apply {
        this.put(label(caption(R.string.profile_load_failed), color = colors.onSurfaceVariant)
          .center())
        this.put(action(caption(R.string.retry)) { presenter.load(userId) }, gap = 4)
      }
    watch(presenter.uiState) { state ->
      val user = state.user ?: initialContact
      controls.render(state)
      loading.isVisible = state.busy || null == user && !state.failed
      retry.isVisible = state.failed
      username.isVisible = null != user
      signature.isVisible = !user?.signature.isNullOrBlank()
      alias.isVisible = !user?.alias.isNullOrBlank()
      if (null != user) {
        val nickname = user.nickname.ifBlank { user.username.ifBlank { getString(R.string.profile_unknown_user) } }
        name.text = nickname
        alias.text = user.alias?.let { getString(R.string.profile_alias, it) }
        username.text = user.username.asHandle().ifBlank { getString(R.string.profile_username_missing) }
        signature.text = user.signature
        if (imageURL != user.avatarURL || imageName != nickname && user.avatarURL.isBlank()) {
          imageURL = user.avatarURL
          imageName = nickname
          face.bindProfilePhoto(nickname, imageURL, 108) { presentActivity(it) }
        }
        updated(user)
      }
      if (state.actionFailed) {
        notice(getString(state.actionError ?: R.string.request_error))
        presenter.clearActionFailure()
      }
    }
    presenter.load(userId)
    column()
      .apply {
        this.put(top(caption(R.string.user_profile_title), ::back))
        this.grow(scroll(column()
          .apply {
            this.gravity = Gravity.CENTER_HORIZONTAL
            this.pad(18, 24)
            this.put(face, 108.dpi, 108.dpi)
            this.put(name, gap = 14)
            this.put(signature, gap = 6)
            this.put(username, gap = 6)
            this.put(alias, gap = 6)
            this.put(controls.root, gap = 12)
            this.put(loading, 36.dpi, 36.dpi, gap = 24)
            this.put(retry, gap = 20)
          }))
        this.addView(controls.send, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
          .apply { this.setMargins(18.dpi, 8.dpi, 18.dpi, 16.dpi) })
      }
  }
}

internal class UserProfileActions(
  context: Context,
  message: (Long) -> Unit,
  mute: (Boolean) -> Unit,
  block: (Boolean) -> Unit,
  remove: () -> Unit,
  editAlias: () -> Unit
) {
  private var state = UserProfileState()
  val send = context.action(context.caption(R.string.profile_message), primary = true) {
    state.conversationId?.let(message)
  }
  private val alias = context.action(context.caption(R.string.profile_edit_alias), click = editAlias)
  private val quiet = SwitchCompat(context)
    .apply {
      val title = context.caption(R.string.profile_mute)
      this.setTag(R.id.localized_text, title)
      this.text = title
      this.textSize = 16f
      this.switchPadding = 12.dpi
      this.minHeight = 56.dpi
      this.background = context.box(context.colors.surface, 18)
      this.setTextColor(context.colors.onSurface)
      this.pad(16, 8)
      this.setOnCheckedChangeListener { _, checked ->
        if (!state.busy && null != state.muted && state.muted != checked) {
          mute(checked)
        }
      }
    }
  private val blockUser = context.action(context.caption(R.string.profile_block)) {
    state.blocked?.let { block(!it) }
  }
  private val delete = context.action(context.caption(R.string.profile_delete_friend), click = remove)
    .apply { this.setTextColor(context.colors.error) }
  val root = context.column()
    .apply {
      this.put(alias)
      this.put(quiet, gap = 12)
      this.put(blockUser, gap = 12)
      this.put(delete)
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
    alias.run {
      isVisible = friend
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
