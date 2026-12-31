package io.github.kerynex.android.modules.contacts

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal class ContactsDot(private val tab: TextView) {
  private val dot = tab.context.box(tab.context.colors.error, 6, tab.context.colors.elevatedSurface)
  private val layout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
    val x = tab.width / 2 + 10.dpi
    val y = tab.paddingTop + 2.dpi
    val radius = 6.dpi
    dot.setBounds(x - radius, y - radius, x + radius, y + radius)
  }
  var count = 0
    private set

  init {
    dot.alpha = 0
    tab.addOnLayoutChangeListener(layout)
    tab.overlay.add(dot)
  }

  fun update(value: Int) {
    count = value
    dot.alpha = if (0 < count) { 255 } else { 0 }
    tab.pendingDescription(count)
  }

  fun close() {
    tab.removeOnLayoutChangeListener(layout)
    tab.overlay.remove(dot)
  }
}

private fun View.pendingDescription(count: Int) {
  val description = if (0 < count) { context.getString(R.string.contacts_pending_count, count) } else { null }
  ViewCompat.setStateDescription(this, description)
}

internal class ContactsBar(
  private val context: Context,
  requests: () -> Unit,
  add: () -> Unit
) {
  private val inbox = ImageButton(context)
    .apply {
      this.contentDescription = context.getString(R.string.contacts_friend_requests)
      this.setTag(R.id.localized_description, R.string.contacts_friend_requests)
      this.setImageResource(R.drawable.ic_ms_inbox)
      this.setColorFilter(context.colors.onSurface)
      this.press(radius = 24, action = requests)
      this.pad(10, 10)
    }
  private val count = context.label(size = 12, color = context.colors.onError, bold = true)
    .center()
    .apply {
      this.background = context.box(context.colors.error, 12)
      this.minHeight = 18.dpi
      this.minWidth = 18.dpi
      this.pad(4, 0)
      this.isVisible = false
      this.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
  val root = context.top(
    context.caption(R.string.tab_contacts),
    null,
    FrameLayout(context)
      .apply {
        this.addView(inbox, 48.dpi, 48.dpi)
        this.addView(count, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END))
      },
    context.iconButton(Glyph.ADD_FRIEND, R.string.contacts_add_friend, add)
  )

  fun requests(value: Int) {
    count.isVisible = 0 < value
    count.text = if (99 < value) { context.getString(R.string.unread_overflow) } else { value.toString() }
    inbox.pendingDescription(value)
  }
}
