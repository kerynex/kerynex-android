package io.github.kerynex.android.modules.contacts

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.R
import io.github.kerynex.android.onMain
import io.github.kerynex.android.text
import io.github.kerynex.android.widgets.ListRow
import io.github.kerynex.android.widgets.label
import org.junit.Assert.*
import org.junit.Test

class DirectoryListTest {
  @Test
  fun contactsAndGroupsKeepLoadingBehindTheRefreshLayout() = onMain { context ->
    for (icon in listOf(R.drawable.ic_ms_contacts, R.drawable.ic_ms_groups)) {
      val page = DirectoryList(context, icon, R.string.contacts_empty, loadingBackground = true) {}
      try {
        val refresh = page.list.parent as SwipeRefreshLayout
        val frame = refresh.parent as FrameLayout
        val spinner = frame.getChildAt(0) as ProgressBar
        assertSame(refresh, frame.getChildAt(1))
        assertEquals(View.VISIBLE, spinner.visibility)
        assertEquals(context.getString(R.string.loading), page.list.contentDescription)
        page.status(DirectoryPhase.FAILED, true)
        assertEquals(View.GONE, spinner.visibility)
        assertTrue(page.list.isClickable)
        page.status(DirectoryPhase.LOADING, true)
        assertEquals(View.VISIBLE, spinner.visibility)
        assertFalse(page.list.isClickable)
        page.status(DirectoryPhase.LOADING, true, noMatch = true)
        assertEquals(View.GONE, spinner.visibility)
        page.status(DirectoryPhase.READY, true)
        assertEquals(View.GONE, spinner.visibility)
      } finally {
        page.close()
      }
    }
  }

  @Test
  fun onlyATapOnTheCurrentErrorCanRetry() = onMain { context ->
    var attempts = 0
    val page = DirectoryList(context, R.drawable.ic_ms_contacts, R.string.contacts_empty, loadingBackground = true) { ++attempts }
    try {
      val list = page.list
      val width = 320.dpi
      val height = 420.dpi
      list.measure(
        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
      )
      list.layout(0, 0, width, height)
      val start = SystemClock.uptimeMillis()
      fun send(action: Int, time: Long, dy: Int = 0) {
        val event = MotionEvent.obtain(start, start + time, action, width / 2f, height / 2f + dy, 0)
        try {
          list.dispatchTouchEvent(event)
        } finally {
          event.recycle()
        }
      }
      page.status(DirectoryPhase.FAILED, true)
      send(MotionEvent.ACTION_DOWN, 0L)
      send(MotionEvent.ACTION_MOVE, 12L, -100.dpi)
      send(MotionEvent.ACTION_UP, 28L, -100.dpi)
      assertEquals(0, attempts)
      send(MotionEvent.ACTION_DOWN, 64L)
      page.status(DirectoryPhase.LOADING, true)
      send(MotionEvent.ACTION_UP, 80L)
      assertEquals(0, attempts)
      page.status(DirectoryPhase.FAILED, true)
      send(MotionEvent.ACTION_DOWN, 100L)
      send(MotionEvent.ACTION_UP, 120L)
      assertEquals(1, attempts)
    } finally {
      page.close()
    }
  }

  @Test
  fun contactsGroupsAndInboxOfferRetryWithoutRemovingCachedRows() = onMain { context ->
    val pages = listOf(
      R.drawable.ic_ms_contacts to R.string.contacts_empty,
      R.drawable.ic_ms_groups to R.string.contacts_groups_empty,
      R.drawable.ic_ms_person_add to R.string.friend_requests_empty
    )
    for ((icon, title) in pages) {
      var attempts = 0
      val page = DirectoryList(context, icon, title) { ++attempts }
      try {
        page.status(DirectoryPhase.LOADING, true)
        assertEquals(context.getString(R.string.loading), page.list.contentDescription)
        assertNull(page.root.text(context.getString(R.string.loading)))
        assertFalse(page.list.isClickable)

        page.status(DirectoryPhase.FAILED, true)
        assertTrue(page.list.performClick())
        assertEquals(1, attempts)

        page.status(DirectoryPhase.READY, true)
        assertEquals(context.getString(title), page.list.contentDescription)
        assertFalse(page.list.isClickable)

        val row = ListRow("cached", Unit) { context.label() }
        page.rows.submitRows(listOf(row))
        page.status(DirectoryPhase.LOADING, false)
        assertNull(page.list.contentDescription)
        page.status(DirectoryPhase.FAILED, false)
        assertSame(row, page.rows.currentList.single())
        val retry = checkNotNull(page.root.text(context.getString(R.string.retry)))
        assertEquals(View.VISIBLE, (retry.parent as View).visibility)
        assertTrue(retry.performClick())
        assertEquals(2, attempts)
        page.status(DirectoryPhase.READY, false)
        assertEquals(View.GONE, (retry.parent as View).visibility)
      } finally {
        page.close()
      }
    }
  }
}
