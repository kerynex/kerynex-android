package io.github.kerynex.android.modules.chat

import android.content.Context
import android.view.View
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal class ChatSelectionBar(private val context: Context, cancel: () -> Unit, confirm: () -> Unit, forward: () -> Unit) {
  private val close = context.iconButton(Glyph.CLOSE, R.string.cancel, cancel)
  private val count = context.label(size = 18, color = context.colors.onPrimaryContainer, bold = true)
    .single()
    .apply { this.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
  private val share = context.action(context.caption(R.string.flow_forward), click = forward)
  private val delete = context.action(context.caption(R.string.chat_action_delete), click = confirm)
    .apply { this.setTextColor(context.colors.error) }

  val root = context.navigationRow(elevated = false)
    .apply {
      this.isVisible = false
      this.setBackgroundColor(context.colors.primaryContainer)
      this.put(close)
      this.grow(count)
      this.put(share)
      this.put(delete)
    }

  fun render(state: ChatSelection) {
    root.isVisible = state.active
    if (!state.active) {
      return
    }
    count.text = context.getString(R.string.chat_selected_count, state.ids.size)
    share.isEnabled = !state.deleting && state.ids.size in 1..20
    delete.isEnabled = !state.deleting
    delete.setText(if (state.deleting) R.string.chat_action_deleting else R.string.chat_action_delete)
  }
}
