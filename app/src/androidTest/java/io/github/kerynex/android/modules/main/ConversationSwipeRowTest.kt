package io.github.kerynex.android.modules.main

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.onMain
import io.github.kerynex.android.text
import org.junit.Assert.*
import org.junit.Test

class ConversationSwipeRowTest {
  @Test
  fun swipeDoesNotOpenOrDeleteAndOnlyOneRowCanBeOpen() = onMain { context ->
    val owner = ConversationSwipes()
    val parent = FrameLayout(context)
    var opened = 0
    var requested = 0
    fun makeRow(): ConversationSwipeRow {
      val row = ConversationSwipeRow(context)
      val content = View(context)
        .apply {
          this.minimumHeight = 64.dpi
          this.setOnClickListener { ++opened }
        }
      row.bind(content, owner) { ++requested }
      parent.addView(row)
      row.measure(
        View.MeasureSpec.makeMeasureSpec(320.dpi, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(64.dpi, View.MeasureSpec.EXACTLY)
      )
      row.layout(0, 0, 320.dpi, 64.dpi)
      return row
    }
    val first = makeRow()
    val second = makeRow()
    fun swipe(row: View) {
      val start = SystemClock.uptimeMillis()
      fun send(action: Int, elapsed: Long, x: Int) {
        val event = MotionEvent.obtain(start, start + elapsed, action, x.dpi.toFloat(), 32.dpi.toFloat(), 0)
        try {
          row.dispatchTouchEvent(event)
        } finally {
          event.recycle()
        }
      }
      send(MotionEvent.ACTION_DOWN, 0, 240)
      send(MotionEvent.ACTION_MOVE, 40, 160)
      send(MotionEvent.ACTION_UP, 80, 150)
    }
    swipe(first)
    swipe(second)
    assertEquals(0, opened)
    assertEquals(0, requested)
    val action = checkNotNull(second.text(context.getString(R.string.chat_action_delete)))
    assertEquals(View.VISIBLE, action.visibility)
    assertTrue(action.performClick())
    assertEquals(1, requested)
    assertFalse(owner.close())
  }
}
