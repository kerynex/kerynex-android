package io.github.kerynex.android.modules.main

import android.view.View
import android.widget.ProgressBar
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.onMain
import io.github.kerynex.android.widgets.ListRow
import io.github.kerynex.android.widgets.RowsAdapter
import io.github.kerynex.android.widgets.items
import org.junit.Assert.*
import org.junit.Test

class ChatsLoadingTest {
  @Test
  fun spinnerIgnoresFabPaddingAndDisappearsWhenRowsCommit() = onMain { context ->
    val rows = RowsAdapter()
    val list = context.items()
      .apply {
        this.adapter = rows
        this.setPadding(0, 0, 0, 88.dpi)
      }
    val refresh = MessageRefreshLayout(context)
      .apply { this.addView(list) }
    val frame = list.withLoadingBackground(refresh)
    list.showLoading(true)
    frame.measure(
      View.MeasureSpec.makeMeasureSpec(360.dpi, View.MeasureSpec.EXACTLY),
      View.MeasureSpec.makeMeasureSpec(480.dpi, View.MeasureSpec.EXACTLY)
    )
    frame.layout(0, 0, frame.measuredWidth, frame.measuredHeight)
    val spinner = frame.getChildAt(0) as ProgressBar
    assertSame(refresh, list.parent)
    assertEquals(View.VISIBLE, spinner.visibility)
    assertEquals(frame.height / 2f, (spinner.top + spinner.bottom) / 2f, 1f)
    assertEquals(frame.width / 2f, (spinner.left + spinner.right) / 2f, 1f)
    rows.submitRows(listOf(ListRow("cached", Unit) { View(context) }))
    assertEquals(View.GONE, spinner.visibility)
    assertNull(list.contentDescription)
    list.showLoading(false)
    rows.submitList(null)
    assertEquals(View.GONE, spinner.visibility)
  }
}
