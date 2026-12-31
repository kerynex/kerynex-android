package io.github.kerynex.android.modules.contacts

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.viewpager2.widget.ViewPager2
import kotlin.math.abs

internal enum class DirectoryDrag { WAIT, INNER, OUTER }

internal fun directoryDrag(dx: Float, dy: Float, slop: Int, canScroll: (Int) -> Boolean): DirectoryDrag {
  if (slop >= maxOf(abs(dx), abs(dy))) {
    return DirectoryDrag.WAIT
  }
  if (abs(dx) <= abs(dy) || canScroll(if (0f < dx) { -1 } else { 1 })) {
    return DirectoryDrag.INNER
  }
  return DirectoryDrag.OUTER
}

internal class DirectoryPager(context: Context, attrs: AttributeSet?, style: Int, res: Int) : FrameLayout(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  val pager = ViewPager2(context)
  private val slop = ViewConfiguration.get(context).scaledTouchSlop
  private var startX = 0f
  private var startY = 0f
  private var drag = DirectoryDrag.WAIT

  init {
    addView(pager)
  }

  override fun dispatchTouchEvent(event: MotionEvent): Boolean {
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        startX = event.x
        startY = event.y
        drag = DirectoryDrag.WAIT
      }
      MotionEvent.ACTION_MOVE -> {
        if (DirectoryDrag.WAIT == drag) {
          drag = directoryDrag(event.x - startX, event.y - startY, slop, pager::canScrollHorizontally)
        }
      }
    }
    val handled = super.dispatchTouchEvent(event)
    // The inner RecyclerView can request interception again while dragging against an edge.
    // Choose one owner for the gesture so reaching the next tab never skips a Home page.
    val ended = MotionEvent.ACTION_UP == event.actionMasked || MotionEvent.ACTION_CANCEL == event.actionMasked
    parent?.requestDisallowInterceptTouchEvent(handled && !ended && DirectoryDrag.OUTER != drag)
    return handled
  }
}
