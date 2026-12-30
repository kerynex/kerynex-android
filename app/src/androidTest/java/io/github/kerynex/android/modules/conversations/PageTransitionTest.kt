package io.github.kerynex.android.modules.conversations

import android.animation.ValueAnimator
import android.graphics.Outline
import android.graphics.Rect
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.R
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.ktv.base.VirtualActivity
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.main.HomeAdapter
import io.github.kerynex.android.onHost
import io.github.kerynex.android.stack
import io.github.kerynex.android.widgets.ListRow
import io.github.kerynex.android.widgets.RecyclerListView
import io.github.kerynex.android.widgets.RowsAdapter
import io.github.kerynex.android.widgets.action
import io.github.kerynex.android.widgets.items
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class PageTransitionTest {
  private class Detail(private val avatar: Boolean, private val clicked: Rect? = null) : VirtualActivity() {
    override val route = "detail"
    lateinit var page: FrameLayout
    var entered = false
    var returned = false
    var destroyed = false
    var liftError = 0f
    var edgeError = 0f
    var measuredEntrance = false
    var measuredReturn = false
    var returnBounds: Rect? = null
    var localTopError = 0
    private var originalOutline: ViewOutlineProvider? = null
    private val outline = Outline()
    private val clip = Rect()

    override fun onCreate(): View {
      page = FrameLayout(context)
      originalOutline = page.outlineProvider
      if (avatar) {
        val photo = FrameLayout(context)
        photo.addView(View(context))
        page.addView(photo, 108.dpi, 108.dpi)
        sharedElement = photo
      }
      return page
    }

    override fun onTransitionProgress(progress: Float, opening: Boolean) {
      val active = if (avatar) 0f == sharedElement?.alpha else page.clipToOutline
      if (active && null != clicked) {
        val expectedLift = 1.dpf * minOf(1f, progress * 5f, (1f - progress) * 5f)
        liftError = maxOf(liftError, abs(page.z - expectedLift))
        val anchor = if (opening) clicked else returnBounds
        page.outlineProvider?.getOutline(page, outline)
        if (null != anchor && outline.getRect(clip)) {
          if (opening) {
            measuredEntrance = true
          } else {
            measuredReturn = true
          }
          // The chat rides the top edge. Compare both edges in the stationary pager's coordinates.
          localTopError = maxOf(localTopError, abs(clip.top))
          val expectedTop = anchor.top * (1f - progress)
          val expectedBottom = anchor.bottom + (page.height - anchor.bottom) * progress
          edgeError = maxOf(edgeError,
            abs(page.translationY + clip.top - expectedTop),
            abs(page.translationY + clip.bottom - expectedBottom))
        }
      }
      if (active && opening && 1f == progress) {
        entered = true
      }
      if (active && !opening && 0f == progress) {
        returned = true
      }
    }

    fun assertRestored() {
      assertEquals(0f, page.translationY, 0f)
      assertEquals(0f, page.translationZ, 0f)
      assertFalse(page.clipToOutline)
      assertSame(originalOutline, page.outlineProvider)
    }

    override fun onDestroy() {
      destroyed = true
    }
  }

  private class Tabs : VirtualActivity() {
    override val route = "tabs"
    lateinit var pager: ViewPager2
    lateinit var list: RecyclerListView
    lateinit var photo: FrameLayout
    lateinit var detail: Detail
    val rows = RowsAdapter()
    var order = listOf("first", "second")
    var resolvedPosition = -1

    override fun onCreate(): View {
      list = context.items()
      list.setPadding(0, 48.dpi, 0, 0)
      list.adapter = rows
      photo = FrameLayout(context)
      photo.addView(View(context), 70.dpi, 70.dpi)
      pager = ViewPager2(context)
      pager.adapter = HomeAdapter(listOf(
        lazy { list },
        lazy { View(context) },
        lazy { View(context) },
        lazy { FrameLayout(context)
          .apply { addView(photo, 70.dpi, 70.dpi) } }
      ))
      return pager
    }

    override fun onStart() {
      rows.submitRows(order.map { key ->
        ListRow(key, key) {
          context.action(context.getString(R.string.tab_chats)) { openRow(key) }
            .apply { this.tag = key }
        }
      })
    }

    private fun rowBounds(row: View): Rect {
      val bounds = Rect()
      row.getLocalVisibleRect(bounds)
      pager.offsetDescendantRectToMyCoords(row, bounds)
      return bounds
    }

    private fun openRow(key: String) {
      val clicked = checkNotNull(rows.attachedRow(list, key))
      detail = Detail(false, rowBounds(clicked))
      detail.originReady = { rows.ready(list) }
      detail.origin = {
        resolvedPosition = rows.currentList.indexOfFirst { it.id == key }
        rows.attachedRow(list, key)
          ?.also { detail.returnBounds = rowBounds(it) }
      }
      presentActivity(detail, clicked)
    }

    fun openAvatar() {
      detail = Detail(true)
      detail.origin = { photo }
      presentActivity(detail)
    }
  }

  @Test
  fun reattachedTabExpandsImmediatelyWithOneDpLiftAndReturnsToMovedRow() {
    checkRow(listOf("second", "first"), 1)
  }

  @Test
  fun displacedRowUsesOrdinaryBack() {
    checkRow(List(100) { it.toString() } + "first", 100)
  }

  private fun checkRow(newOrder: List<String>, position: Int) = onHost {
    assumeTrue(ValueAnimator.areAnimatorsEnabled())
    val tabs = Tabs()
    onActivity { host ->
      host.stack.run {
        close()
        bind(tabs, emptyList())
        start()
      }
    }
    awaitView("initial messages tab") { null != tabs.rows.attachedRow(tabs.list, "first") }
    onActivity { tabs.pager.setCurrentItem(3, false) }
    awaitView("Me tab") { tabs.photo.isShown && tabs.photo.isLaidOut }
    onActivity { tabs.pager.setCurrentItem(0, false) }
    awaitView("reattached messages tab") {
      tabs.list.isShown && null != tabs.rows.attachedRow(tabs.list, "first")
    }
    onActivity {
      assertTrue(checkNotNull(tabs.rows.attachedRow(tabs.list, "first"))
        .performClick())
    }
    awaitView("row expansion") { tabs.detail.entered }
    onActivity { host ->
      assertTrue(tabs.detail.measuredEntrance)
      tabs.detail.assertRestored()
      if (1 != position) {
        // Reset the layout manager's anchor so the old first item is not kept in view after insertions.
        tabs.rows.submitList(null)
      }
      tabs.order = newOrder
      assertTrue(host.stack.onBackPressed())
    }
    awaitView("detail destruction") { tabs.detail.destroyed }
    onActivity {
      assertEquals(0, tabs.detail.localTopError)
      assertTrue("Both edges must move with the first positive progress", 1f >= tabs.detail.edgeError)
      assertEquals(0f, tabs.detail.liftError, 0.0001f)
      tabs.detail.assertRestored()
      assertEquals(position, tabs.resolvedPosition)
      if (1 == position) {
        assertTrue(tabs.detail.measuredReturn)
        assertTrue(tabs.detail.returned)
        assertEquals(1f, checkNotNull(tabs.rows.attachedRow(tabs.list, "first")).alpha, 0f)
      } else {
        assertFalse(tabs.detail.measuredReturn)
        assertFalse(tabs.detail.returned)
      }
    }
  }

  @Test
  fun sharedPhotoReturnsAfterItsContentsChange() = onHost {
    assumeTrue(ValueAnimator.areAnimatorsEnabled())
    val tabs = Tabs()
    onActivity { host ->
      host.stack.run {
        close()
        bind(tabs, emptyList())
        start()
      }
      tabs.pager.setCurrentItem(3, false)
    }
    awaitView("Me avatar") { tabs.photo.isShown && tabs.photo.isLaidOut }
    onActivity { tabs.openAvatar() }
    awaitView("shared avatar entrance") { tabs.detail.entered }
    onActivity { host ->
      tabs.photo.removeAllViews()
      tabs.photo.addView(View(host), 70.dpi, 70.dpi)
      assertTrue(host.stack.onBackPressed())
    }
    awaitView("shared avatar dismissal") { tabs.detail.destroyed }
    onActivity {
      assertTrue(tabs.detail.returned)
      assertEquals(1f, tabs.photo.alpha, 0f)
    }
  }
}
