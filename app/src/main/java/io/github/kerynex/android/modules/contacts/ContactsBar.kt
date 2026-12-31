package io.github.kerynex.android.modules.contacts

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal class ContactsDot(private val tab: TextView) {
  private val dot = tab.context.box(tab.context.colors.error, 6, tab.context.colors.surface)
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
  select: (Int) -> Unit,
  requests: () -> Unit,
  add: () -> Unit
) {
  private val people = tab(R.string.contacts_section_contacts) { select(0) }
  private val groups = tab(R.string.contacts_group_chats) { select(1) }
  private val line = View(context)
    .apply { this.background = context.box(context.colors.primary, 2) }
  private val symbol = ContactsAddDrawable(context.colors.onSurface)
  private val action = button(R.string.contacts_add_friend, add)
    .apply { this.setImageDrawable(symbol) }
  private val inbox = button(R.string.contacts_friend_requests, requests)
    .apply {
      this.setImageResource(R.drawable.ic_ms_inbox)
      this.setColorFilter(context.colors.onSurface)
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
  private val tabs = context.row()
    .apply {
      this.grow(people)
      this.grow(groups)
    }
  val root = context.navigationRow()
    .apply {
      this.setBackgroundColor(context.colors.surface)
      this.grow(FrameLayout(context)
        .apply {
          this.addView(tabs)
          this.addView(line, FrameLayout.LayoutParams(36.dpi, 4.dpi, Gravity.BOTTOM))
        })
      this.put(FrameLayout(context)
        .apply {
          this.addView(inbox, 48.dpi, 48.dpi)
          this.addView(count, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END))
        })
      this.put(action, 48.dpi, 48.dpi)
    }

  init {
    tabs.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> slide(symbol.progress) }
    selectTab(0)
    slide(0f)
  }

  private fun button(description: Int, action: () -> Unit) = ImageButton(context)
    .apply {
      this.contentDescription = context.getString(description)
      this.setTag(R.id.localized_description, description)
      this.press(radius = 24, action = action)
      this.pad(10, 10)
    }

  private fun tab(title: Int, action: () -> Unit) = context.label(context.caption(title), 16, bold = true)
    .center()
    .single()
    .apply {
      this.minHeight = TOP_BAR_HEIGHT.dpi
      this.pad(4, 12)
      this.press(radius = 12, action = action)
    }

  fun selectTab(index: Int) {
    people.isSelected = 0 == index
    groups.isSelected = 1 == index
    val label = if (0 == index) { R.string.contacts_add_friend } else { R.string.group_chats_create }
    action.run {
      contentDescription = context.getString(label)
      setTag(R.id.localized_description, label)
    }
  }

  fun slide(progress: Float) {
    val palette = context.colors
    people.setTextColor(ColorUtils.blendARGB(palette.primary, palette.onSurfaceVariant, progress))
    groups.setTextColor(ColorUtils.blendARGB(palette.onSurfaceVariant, palette.primary, progress))
    val from = people.left + people.width / 2f
    val to = groups.left + groups.width / 2f
    line.translationX = from + (to - from) * progress - 18.dpi
    symbol.progress = progress
  }

  fun requests(value: Int) {
    count.isVisible = 0 < value
    count.text = if (99 < value) { context.getString(R.string.unread_overflow) } else { value.toString() }
    inbox.pendingDescription(value)
  }
}
