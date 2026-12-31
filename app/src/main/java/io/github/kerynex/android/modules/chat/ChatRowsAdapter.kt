package io.github.kerynex.android.modules.chat

import androidx.recyclerview.widget.DiffUtil
import io.github.kerynex.android.widgets.ListRow
import io.github.kerynex.android.widgets.RowSlots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ChatRowsAdapter(private val scope: CoroutineScope) : RowSlots() {
  override var currentList = emptyList<ListRow>()
    private set
  private var diff: Job? = null

  override fun onBindViewHolder(holder: RowSlots.Holder, position: Int) {
    val content = currentList[position].content
    val previous = holder.slot.getChildAt(0)?.tag as? MessageFooter
    if (content is MessageRowKey && null != previous && previous.update(content)) {
      return
    }
    super.onBindViewHolder(holder, position)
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
