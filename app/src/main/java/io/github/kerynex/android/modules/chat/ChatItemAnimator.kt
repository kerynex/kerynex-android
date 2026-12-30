package io.github.kerynex.android.modules.chat

import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.RecyclerView

internal class ChatItemAnimator : DefaultItemAnimator() {
  private var count = 0
  private var shift = 0

  init {
    supportsChangeAnimations = false
    removeDuration = 110L
    moveDuration = 150L
  }

  fun prepare(list: RecyclerView, added: Int) {
    if (0 == count) {
      list.doOnPreDraw {
        count = 0
        shift = 0
      }
    }
    count += added
  }

  override fun animateMove(holder: RecyclerView.ViewHolder, fromX: Int, fromY: Int, toX: Int, toY: Int): Boolean {
    if (0 == count) {
      dispatchMoveFinished(holder)
      return false
    }
    return super.animateMove(holder, fromX, fromY, toX, toY)
  }

  override fun animateAdd(holder: RecyclerView.ViewHolder): Boolean {
    val row = holder.itemView
    val list = row.parent as? RecyclerView
    if (null == list || holder.bindingAdapterPosition !in 0 until count) {
      dispatchAddFinished(holder)
      return false
    }
    // A single offset keeps mixed-height bubbles together on rapid consecutive sends.
    if (0 == shift) {
      val layout = list.layoutManager
      val previous = layout?.findViewByPosition(count)
      val edge = if (null == previous) list.height else maxOf(list.height, previous.bottom + previous.translationY.toInt())
      val top = layout?.findViewByPosition(count - 1)?.top ?: row.top
      shift = (edge - top).coerceAtLeast(1)
    }
    return super.animateMove(holder, row.left, row.top + shift, row.left, row.top)
  }
}
