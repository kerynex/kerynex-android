package io.github.kerynex.android.widgets

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

internal class ListRow(val id: String, val content: Any?, val create: () -> View)

internal class RowsAdapter : ListAdapter<ListRow, RowsAdapter.Holder>(Diff) {
  class Holder(val slot: FrameLayout) : RecyclerView.ViewHolder(slot)

  private object Diff : DiffUtil.ItemCallback<ListRow>() {
    override fun areItemsTheSame(oldItem: ListRow, newItem: ListRow) = oldItem.id == newItem.id
    override fun areContentsTheSame(oldItem: ListRow, newItem: ListRow) = java.util.Objects.deepEquals(oldItem.content, newItem.content)
  }

  init {
    stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
  }

  private var committing = false

  fun submitRows(rows: List<ListRow>) {
    committing = true
    submitList(rows) { committing = false }
  }

  fun ready(list: RecyclerView) = !committing && !list.hasPendingAdapterUpdates() && !list.isComputingLayout

  fun attachedRow(list: RecyclerView, id: String): View? {
    val position = currentList.indexOfFirst { it.id == id }
    if (0 > position) {
      return null
    }
    val holder = list.findViewHolderForAdapterPosition(position) as? Holder ?: return null
    return holder.slot.getChildAt(0)
      ?.takeIf { id == it.tag && holder.bindingAdapterPosition == position }
  }

  override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(FrameLayout(parent.context)
    .apply {
      val horizontal = (parent as? RecyclerView)?.layoutManager?.canScrollHorizontally() ?: false
      val width = if (horizontal) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
      this.layoutParams = RecyclerView.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
    })

  override fun onBindViewHolder(holder: Holder, position: Int) {
    holder.slot.run {
      removeAllViews()
      addView(getItem(position)
        .create(), ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
  }

  override fun onViewRecycled(holder: Holder) {
    holder.slot.removeAllViews()
  }
}
