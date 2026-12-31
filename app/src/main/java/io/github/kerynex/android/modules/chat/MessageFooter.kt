package io.github.kerynex.android.modules.chat

import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import java.util.Date

internal data class SenderAnchor(val message: String, val user: Int)

internal data class SenderStamp(val anchor: SenderAnchor, val name: String, val avatarURL: String?)

internal data class MessageRowKey(
  val item: ChatMessageItem,
  val bubble: List<Any?>,
  val own: Boolean,
  val sender: SenderStamp?,
  val timestamp: Long?
)

// Footer changes should leave the image, waveform and other message content attached.
internal class MessageFooter(
  private val root: LinearLayout,
  private var key: MessageRowKey,
  private val open: ((SenderStamp, View) -> Unit)?
) {
  private val context = root.context
  private var footer: View? = null

  init {
    root.tag = this
    render()
  }

  fun update(next: MessageRowKey): Boolean {
    if (key.item != next.item || key.own != next.own || key.bubble != next.bubble || key == next) {
      return false
    }
    key = next
    footer?.let { root.removeView(it) }
    footer = null
    render()
    return true
  }

  private fun render() {
    val sender = key.sender
    val time = key.timestamp?.let {
      DateFormat.getTimeFormat(context)
        .format(Date(it))
    }
    val text = when {
      null == sender -> time ?: return
      null == time   -> sender.name
      else           -> context.getString(R.string.details_pair, sender.name, time)
    }
    val caption = context.label(text, 12, context.colors.onSurfaceVariant, renderEmoji = null != sender)
      .apply {
        this.maxLines = 2
        this.ellipsize = TextUtils.TruncateAt.END
      }
    val line = if (null == sender) {
      caption
    } else {
      val face = context.avatar(sender.name, sender.avatarURL, 28)
        .apply { this.tag = sender.anchor }
      val target = FrameLayout(context)
        .apply {
          this.addView(face, FrameLayout.LayoutParams(28.dpi, 28.dpi, Gravity.CENTER))
          if (null != open) {
            this.contentDescription = context.getString(R.string.details_pair, context.getString(R.string.user_profile_title), sender.name)
            this.press(radius = 24) { open.invoke(sender, face) }
          }
        }
      context.row()
        .apply {
          this.put(target, 48.dpi, 48.dpi)
          this.put(caption)
        }
    }
    root.addView(line, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
      .apply {
        this.gravity = if (key.own) Gravity.END else Gravity.START
        this.marginStart = if (null == sender) 16.dpi else 2.dpi
        this.marginEnd = 16.dpi
        this.bottomMargin = if (null == sender) 4.dpi else 0
      })
    footer = line
  }
}
