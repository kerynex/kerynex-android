package io.github.kerynex.android.modules.main

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlin.math.abs

internal class MessageRefreshLayout(context: Context, attrs: AttributeSet?) : SwipeRefreshLayout(context, attrs) {
  constructor(context: Context) : this(context, null)

  var menu: FloatingMenu? = null
  private val slop = ViewConfiguration.get(context).scaledTouchSlop
  private var startX = 0f
  private var pivot = 0f
  private var tracking = false
  private var vertical = false

  // Observe before pull-to-refresh can intercept. An empty list and a list at either
  // edge still receive the same gesture, even when RecyclerView consumes no distance.
  override fun dispatchTouchEvent(event: MotionEvent): Boolean {
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN         -> {
        tracking = true
        vertical = false
        startX = event.x
        pivot = event.y
      }
      MotionEvent.ACTION_MOVE         -> {
        if (tracking) {
          track(event.x, event.y)
        }
      }
      MotionEvent.ACTION_POINTER_DOWN,
      MotionEvent.ACTION_CANCEL,
      MotionEvent.ACTION_UP           -> tracking = false
    }
    return super.dispatchTouchEvent(event)
  }

  private fun track(x: Float, y: Float) {
    val dy = y - pivot
    if (!vertical && slop < abs(x - startX) && abs(x - startX) > abs(dy)) {
      tracking = false
      return
    }
    if (slop >= abs(dy)) {
      return
    }
    vertical = true
    pivot = y
    if (0f > dy) {
      menu?.hide()
    } else {
      menu?.show()
    }
  }
}
