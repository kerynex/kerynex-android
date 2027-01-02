package io.github.kerynex.android.modules.contacts

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.core.view.ViewCompat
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

internal class ContactsBar(context: Context, create: () -> Unit, add: () -> Unit) {
  val root = context.top(
    context.caption(R.string.tab_contacts),
    null,
    context.iconButton(Glyph.CREATE_GROUP, R.string.group_chats_create, create),
    context.iconButton(Glyph.ADD_FRIEND, R.string.contacts_add_friend, add)
  )
}
