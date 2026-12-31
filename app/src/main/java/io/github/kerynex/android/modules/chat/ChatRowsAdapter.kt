package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.MessageContent
import android.content.res.ColorStateList
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.CheckBox
import android.widget.FrameLayout
import androidx.recyclerview.widget.DiffUtil
import io.github.kerynex.android.core.previewText
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.conversations.localizedMessage
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.util.ViewUtils.cancelHighlightBlink
import io.github.kerynex.android.widgets.ListRow
import io.github.kerynex.android.widgets.RowSlots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ChatRowsAdapter(
  private val scope: CoroutineScope,
  private val onToggleSelection: (Long) -> Boolean = { false }
) : RowSlots() {
  private val selectionPayload = Any()
  private var selection = ChatSelection()
  override var currentList = emptyList<ListRow>()
    private set
  private var diff: Job? = null

  fun showSelection(state: ChatSelection) {
    val previous = selection
    selection = state
    if (previous.active != state.active || state.active && previous.deleting != state.deleting) {
      notifyItemRangeChanged(0, itemCount, selectionPayload)
    } else if (state.active && previous.ids != state.ids) {
      currentList.forEachIndexed { index, row ->
        val id = (row.content as? MessageRowKey)?.item?.selectableId ?: return@forEachIndexed
        if ((id in previous.ids) != (id in state.ids)) {
          notifyItemChanged(index, selectionPayload)
        }
      }
    }
  }

  override fun onBindViewHolder(holder: RowSlots.Holder, position: Int, payloads: MutableList<Any>) {
    if (payloads.isNotEmpty() && payloads.all { it === selectionPayload }) {
      renderSelection(holder.slot, currentList[position].content as? MessageRowKey)
    } else {
      onBindViewHolder(holder, position)
    }
  }

  override fun onBindViewHolder(holder: RowSlots.Holder, position: Int) {
    val content = currentList[position].content as? MessageRowKey
    val previous = holder.slot.getChildAt(0)?.tag as? MessageFooter
    if (null == content || null == previous || !previous.update(content)) {
      holder.slot.cancelHighlightBlink()
      super.onBindViewHolder(holder, position)
    }
    renderSelection(holder.slot, content)
  }

  override fun onViewRecycled(holder: RowSlots.Holder) {
    holder.slot.cancelHighlightBlink()
    super.onViewRecycled(holder)
  }

  // Keep the media view and its playback attached. A full-row hit target also covers links and reactions.
  private fun renderSelection(slot: FrameLayout, key: MessageRowKey?) {
    val overlay = slot.getChildAt(1)
    if (!selection.active || null == key || key.item.content is MessageContent.GroupEvent) {
      if (null != overlay) {
        slot.removeView(overlay)
        slot.getChildAt(0).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
      }
      return
    }
    val id = key.item.selectableId
    val check = overlay as? CheckBox ?: CheckBox(slot.context)
      .apply {
        this.minimumHeight = 0
        this.minHeight = 0
        this.isClickable = true
        this.layoutDirection = if (key.own) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        this.buttonDrawable = this.buttonDrawable
          ?.takeIf { null != id }
          ?.let { InsetDrawable(it, 12.dpi, 0, 12.dpi, 0) }
        this.buttonTintList = ColorStateList(
          arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
          intArrayOf(context.colors.primary, context.colors.outline)
        )
        this.importantForAccessibility = if (null == id) View.IMPORTANT_FOR_ACCESSIBILITY_NO else View.IMPORTANT_FOR_ACCESSIBILITY_YES
        slot.getChildAt(0).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        slot.addView(this, MATCH_PARENT, MATCH_PARENT)
      }
    if (null == id) {
      check.isEnabled = false
      check.background = null
      return
    }
    check.run {
      isEnabled = !selection.deleting
      isChecked = id in selection.ids
      contentDescription = localizedMessage(context, key.item.content.previewText())
      setBackgroundColor(if (isChecked) context.colors.chatSelectedRow else context.colors.transparent)
      setOnClickListener { isChecked = onToggleSelection(id) }
    }
  }

  fun submitList(rows: List<ListRow>, outgoing: Boolean, committed: () -> Unit) {
    diff?.cancel()
    val old = currentList
    val added = rows.size - old.size
    // New messages (and sometimes a date) go at the front of the reversed timeline.
    // Commit them in the tap event, without waiting behind history loads or an earlier send.
    if (old.isEmpty() || outgoing && 0 < added && old.indices.all { old[it].id == rows[it + added].id }) {
      currentList = rows
      if (0 < added) {
        notifyItemRangeInserted(0, added)
      }
      for (index in old.indices) {
        if (!old[index].hasSameContent(rows[index + added])) {
          notifyItemChanged(index + added)
        }
      }
      committed()
      return
    }
    diff = scope.launch {
      val changes = withContext(Dispatchers.Default) {
        DiffUtil.calculateDiff(object : DiffUtil.Callback() {
          override fun getOldListSize() = old.size
          override fun getNewListSize() = rows.size
          override fun areItemsTheSame(before: Int, after: Int) = old[before].id == rows[after].id
          override fun areContentsTheSame(before: Int, after: Int) = old[before].hasSameContent(rows[after])
        })
      }
      currentList = rows
      changes.dispatchUpdatesTo(this@ChatRowsAdapter)
      committed()
    }
  }
}
