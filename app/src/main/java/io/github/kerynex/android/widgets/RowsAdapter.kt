package io.github.kerynex.android.widgets

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.AsyncListDiffer
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView

internal class ListRow(val id: String, val content: Any?, val create: () -> View) {
  fun hasSameContent(other: ListRow) = java.util.Objects.deepEquals(content, other.content)
}

internal abstract class RowSlots : RecyclerView.Adapter<RowSlots.Holder>() {
  class Holder(val slot: FrameLayout) : RecyclerView.ViewHolder(slot)

  abstract val currentList: List<ListRow>

  init {
    stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
  }

  override fun getItemCount() = currentList.size

  override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(FrameLayout(parent.context)
    .apply {
      val horizontal = (parent as? RecyclerView)?.layoutManager?.canScrollHorizontally() ?: false
      val width = if (horizontal) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
      this.layoutParams = RecyclerView.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
    })

  override fun onBindViewHolder(holder: Holder, position: Int) {
    holder.slot.run {
      removeAllViews()
      addView(currentList[position].create(), ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
  }

  override fun onViewRecycled(holder: Holder) {
    holder.slot.removeAllViews()
  }
}

internal class RowsAdapter : RowSlots() {
  private object Diff : DiffUtil.ItemCallback<ListRow>() {
    override fun areItemsTheSame(oldItem: ListRow, newItem: ListRow) = oldItem.id == newItem.id
    override fun areContentsTheSame(oldItem: ListRow, newItem: ListRow) = oldItem.hasSameContent(newItem)
  }

  private val differ = AsyncListDiffer(this, Diff)
  override val currentList: List<ListRow> get() = differ.currentList
  private var committing = false

  fun submitList(rows: List<ListRow>?, committed: Runnable? = null) {
    // An empty adapter has no diff to compute. Commit the next data or error state in the same frame.
    differ.submitList(rows?.takeIf { it.isNotEmpty() }, committed)
  }

  fun submitRows(rows: List<ListRow>, committed: (() -> Unit)? = null) {
    committing = true
    submitList(rows) {
      committing = false
      committed?.invoke()
    }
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
}
