package io.github.kerynex.android.modules.search

import android.view.View
import android.widget.EditText
import androidx.core.view.WindowInsetsCompat
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.R
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.front
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.onHost
import io.github.kerynex.android.onMain
import io.github.kerynex.android.stack
import io.github.kerynex.android.text
import io.github.kerynex.android.tree
import io.github.kerynex.android.widgets.ListRow
import io.github.kerynex.android.widgets.RecyclerListView
import io.github.kerynex.android.widgets.items
import io.github.kerynex.android.widgets.showRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchInsetsTest {
  @Test
  fun contactSearchHasNoTabsAndKeepsTheFieldAndEmptyListInPlace() = onHost {
    onActivity { it.navigate(Routes.searchRoute(Routes.SEARCH_TAB_USERS)) }
    awaitView("empty contacts search") {
      stack.currentActivity is SearchActivity && front.tree()
        .filterIsInstance<RecyclerListView>()
        .any { it.isShown && it.isLaidOut && getString(R.string.search_hint) == it.contentDescription }
    }
    onActivity { host ->
      val page = host.stack.currentActivity as SearchActivity
      val field = host.front.tree()
        .filterIsInstance<EditText>()
        .single()
      fun assertPeopleOnly() {
        assertNull(host.front.text(host.getString(R.string.search_tab_users)))
        assertNull(host.front.text(host.getString(R.string.search_tab_messages)))
        assertFalse(host.front.tree()
          .any { it is ViewPager2 })
      }
      assertPeopleOnly()
      val list = host.front.tree()
        .filterIsInstance<RecyclerListView>()
        .single()
      val bounds = listOf(field, list)
      fun positions() = bounds.map { view ->
        val position = IntArray(2)
        view.getLocationInWindow(position)
        position[1] to view.height
      }
      val initial = positions()
      for (ime in listOf(0, 128, 256, 0)) {
        assertEquals(24.dpi, page.insets(WindowInsetsCompat.CONSUMED, 24.dpi, 24.dpi + ime.dpi))
        assertEquals(0, list.paddingBottom)
        assertEquals(initial, positions())
      }
      // Clear during the debounce interval so no network lookup runs.
      field.setText("query")
      assertPeopleOnly()
      assertEquals(host.getString(R.string.loading), list.contentDescription)
      assertFalse(list.isClickable)
      field.text.clear()
      assertEquals(host.getString(R.string.search_hint), list.contentDescription)
      assertEquals(initial, positions())
    }
  }

  @Test
  fun globalSearchRetainsBothTabsWhenTyping() = onHost {
    onActivity { it.navigate(Routes.searchRoute(Routes.SEARCH_TAB_MESSAGES)) }
    awaitView("global search") {
      stack.currentActivity is SearchActivity && front.tree()
        .any { it is EditText && it.isShown && it.isLaidOut }
    }
    onActivity { host ->
      val field = host.front.tree()
        .filterIsInstance<EditText>()
        .single()
      field.setText("query")
      val pager = host.front.tree()
        .filterIsInstance<ViewPager2>()
        .single()
      assertTrue(pager.isShown)
      assertEquals(2, checkNotNull(pager.adapter).itemCount)
      assertTrue(checkNotNull(host.front.text(host.getString(R.string.search_tab_messages))).isShown)
      assertTrue(checkNotNull(host.front.text(host.getString(R.string.search_tab_users))).isShown)
      field.text.clear()
      assertFalse(pager.isShown)
    }
  }

  @Test
  fun bottomRangeAppearsOnlyWithResultsAndAllowsManualScrolling() = onMain { context ->
    val list = context.items()
    list.emptyState(R.drawable.ic_ms_search_off, R.string.search_hint)
    val width = 320.dpi
    val height = 280.dpi
    fun layout() {
      list.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
      list.layout(0, 0, width, height)
    }
    list.setKeyboardInset(120.dpi)
    layout()
    assertEquals(0, list.paddingBottom)
    list.showRows(List(4) { index ->
      ListRow(index.toString(), index) {
        View(context)
          .apply { this.minimumHeight = 60.dpi }
      }
    })
    layout()
    assertEquals(120.dpi, list.paddingBottom)
    assertEquals(0, list.getChildAt(0).top)
    assertTrue(list.canScrollVertically(1))
    list.scrollBy(0, height)
    val last = checkNotNull(list.findViewHolderForAdapterPosition(3))
    assertEquals(height - 120.dpi, last.itemView.bottom)
    assertFalse(list.canScrollVertically(1))
    list.adapter = null
    layout()
    assertEquals(0, list.paddingBottom)
  }
}
