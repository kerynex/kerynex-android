package io.github.kerynex.android.modules.main

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.Space
import io.github.kerynex.android.R
import io.github.kerynex.android.core.ProfileData
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import kotlin.math.ceil

internal class ProfileHeader(private val context: Context, edit: (View) -> Unit) {
  private val nickname = context.label(size = 18, bold = true).single()
  private val signature = context.label(size = 14, color = context.colors.onSurfaceVariant).single()
  private val handle = context.label(size = 14, color = context.colors.primary).single()
  // Keep both edges aligned even when large fonts need more than the standard avatar height.
  private val textHeight = nickname.lineHeight + signature.lineHeight + handle.lineHeight + 8.dpi
  private val size = maxOf(72, 2 * ceil(textHeight / 2.dpf).toInt())
  private var avatarKey: Pair<String?, String>? = null
  private val face = FrameLayout(context).apply {
    this.contentDescription = context.getString(R.string.edit_profile_title)
    this.setTag(R.id.localized_description, R.string.edit_profile_title)
    this.press(radius = size / 2) { edit(this) }
    this.foreground = background
    this.background = null
  }

  val root = context.row().apply {
    this.pad(16, 12)
    this.put(face, size.dpi, size.dpi)
    this.put(context.column().apply {
      this.setPaddingRelative(12.dpi, 0, 8.dpi, 0)
      this.put(nickname)
      this.grow(Space(context))
      this.put(signature)
      this.grow(Space(context))
      this.put(handle)
    }, width = 0, height = size.dpi, weight = 1f)
  }

  fun render(user: ProfileData) {
    nickname.text = user.nickname
    signature.text = user.signature
    handle.text = user.username.asHandle()
    val key = user.nickname.takeIf { user.avatarURL.isBlank() } to user.avatarURL
    if (key != avatarKey) {
      avatarKey = key
      face.run {
        removeAllViews()
        addView(context.avatar(user.nickname, user.avatarURL, size), MATCH_PARENT, MATCH_PARENT)
      }
    }
  }
}
