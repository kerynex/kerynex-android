package io.github.kerynex.android.modules.search

import android.animation.ValueAnimator
import io.github.kerynex.android.modules.theme.isNightMode
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import androidx.core.graphics.ColorUtils
import androidx.core.view.doOnPreDraw
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.R
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.button
import io.github.kerynex.android.front
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.main.HomeActivity
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.onHost
import io.github.kerynex.android.onMain
import io.github.kerynex.android.stack
import io.github.kerynex.android.text
import io.github.kerynex.android.tree
import io.github.kerynex.android.widgets.Actionbar
import io.github.kerynex.android.widgets.RecyclerListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTransitionTest {
  @Test
  fun homeSearchRevealsTheBarFor180msThenWipesFor440ms() = onMain { context ->
    val frames = listOf(0, 90, 180, 210, 230, 250, 280, 400, 510, 620)
    val tint = ColorUtils.setAlphaComponent(context.colors.primary, 51)
    val revealed = ColorUtils.compositeColors(tint, context.colors.searchSurface)
    assertEquals(tint, context.colors.searchReveal)
    for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
      val close = ImageButton(context)
      val results = View(context)
      val editor = EditText(context)
      val layout = HomeSearchLayout(editor, close, results)
      val icon = close.drawable as SearchCloseDrawable
      val bar = close.parent as Actionbar
      val width = 360.dpi
      val height = 720.dpi
      layout.root.run {
        layoutDirection = direction
        measure(
          View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        layout(0, 0, width, height)
      }
      assertEquals(58.dpi, bar.height)
      assertEquals(bar.bottom, results.top)
      assertEquals(48.dpi, close.width)
      val trailing = if (View.LAYOUT_DIRECTION_RTL == direction) close.left else width - close.right
      assertEquals(8.dpi, trailing)
      assertEquals(2, bar.childCount)
      // Drive normalized progress directly so the device's animator scale cannot affect the boundary.
      for (elapsed in frames) {
        layout.setProgress(elapsed / 620f, opening = true)
        val visible = results.clipBounds?.height() ?: results.height
        if (180 >= elapsed) {
          assertEquals(0, visible)
        } else if (620 == elapsed) {
          assertEquals(results.height, visible)
          assertEquals(4.dpf, bar.elevation, 0f)
        } else {
          assertTrue(0 < visible && results.height > visible)
        }
        val color = (bar.background as ColorDrawable).color
        assertTrue(3.0 <= ColorUtils.calculateContrast(editor.currentHintTextColor, color))
        if (context.isNightMode) assertEquals(context.colors.elevatedSurface, color) else when (elapsed) {
          90, 180  -> assertEquals(revealed, color)
          210      -> assertTrue(revealed != color && context.colors.searchSurface != color)
          280, 620 -> assertEquals(context.colors.searchSurface, color)
        }
        when (elapsed) {
          0    -> assertEquals(0f, icon.progress, 0f)
          90   -> assertTrue(0f < icon.progress && 1f > icon.progress)
          else -> assertEquals(1f, icon.progress, 0f)
        }
      }
      layout.setProgress(.45f, opening = false)
      assertEquals(0, results.clipBounds?.height())
      assertEquals(1f, icon.progress, 0f)
      layout.setProgress(0f, opening = false)
      assertEquals(0f, icon.progress, 0f)

      // The full exit has a different split. An interrupted entrance must reverse without jumping.
      layout.setProgress(.41f, opening = true)
      val before = checkNotNull(results.clipBounds)
        .height()
      val color = (bar.background as ColorDrawable).color
      assertTrue(0 < before)
      layout.setProgress(.41f, opening = false)
      assertEquals(before, results.clipBounds?.height())
      assertEquals(color, (bar.background as ColorDrawable).color)
    }
  }

  @Test
  fun chatsIconOpensSearchBeforeFocusAndClearsBeforeClosing() = onHost {
    val home = HomeActivity()
    onActivity { host ->
      host.stack.replaceRoot(home, emptyList(), true)
    }
    awaitView("Chats search action") {
      front.tree()
        .any { it.isLaidOut && it.isShown && getString(R.string.search_placeholder) == it.contentDescription }
    }
    lateinit var search: ImageButton
    lateinit var field: EditText
    onActivity { host ->
      search = host.button(R.string.search_placeholder) as ImageButton
      assertTrue(null == host.front.text(host.getString(R.string.search_placeholder)))
      assertEquals(58.dpi, (search.parent as Actionbar).height)
      assertTrue(search.performClick())
      (host.stack.currentActivity as SearchActivity).checkDurations()
      field = host.front.tree()
        .filterIsInstance<EditText>()
        .single()
      if (ValueAnimator.areAnimatorsEnabled()) {
        assertFalse(field.hasFocus())
        val list = host.front.tree()
          .filterIsInstance<RecyclerListView>()
          .single()
        assertEquals(0, list.clipBounds?.height())
      }
    }
    awaitView("search page ready for input") { field.hasFocus() && !search.isShown }
    onActivity { host ->
      val close = host.button(R.string.chat_close_search) as ImageButton
      assertEquals(1f, (close.drawable as SearchCloseDrawable).progress, 0f)
      assertEquals(58.dpi, (close.parent as Actionbar).height)
      field.setText("message")
      assertTrue(host.button(R.string.search_clear).performClick())
      assertTrue(field.text.isEmpty())
      assertTrue(host.stack.currentActivity is SearchActivity)
      assertTrue(host.button(R.string.chat_close_search).performClick())
    }
    awaitView("Chats search button restored") { search.isShown && !field.isAttachedToWindow }
    onActivity { host ->
      assertSame(home, host.stack.currentActivity)
      assertEquals(0f, (search.drawable as SearchCloseDrawable).progress, 0f)
    }
  }

  @Test
  fun backBeforeTheFirstFrameCancelsTheKeyboardRequest() = onHost {
    val home = HomeActivity()
    onActivity { host ->
      host.stack.replaceRoot(home, emptyList(), true)
    }
    awaitView("Chats search ready") {
      front.tree()
        .any { it.isLaidOut && it.isShown && getString(R.string.search_placeholder) == it.contentDescription }
    }
    var finished = false
    lateinit var input: EditText
    onActivity { host ->
      assertTrue(host.button(R.string.search_placeholder).performClick())
      input = host.front.tree()
        .filterIsInstance<EditText>()
        .single()
      assertTrue(host.stack.onBackPressed())
      host.front.doOnPreDraw { finished = true }
    }
    awaitView("search dismissed") { finished && !input.isAttachedToWindow }
    onActivity { host ->
      assertSame(home, host.stack.currentActivity)
      assertFalse(input.hasFocus())
      assertTrue(host.button(R.string.search_placeholder).isShown)
    }
  }

  @Test
  fun discoverSearchCoversCreateAndClosesOnTheSearchIcon() = checkDiscover(View.LAYOUT_DIRECTION_LTR)

  @Test
  fun mirroredDiscoverSearchAlsoCoversCreate() = checkDiscover(View.LAYOUT_DIRECTION_RTL)

  private fun checkDiscover(direction: Int) = onHost {
    val home = HomeActivity(Routes.AGENT_SEARCH)
    lateinit var search: ImageButton
    lateinit var create: ImageButton
    lateinit var searchBounds: Rect
    lateinit var createBounds: Rect
    lateinit var page: SearchActivity
    lateinit var field: EditText
    onActivity { host ->
      host.stack.run {
        layoutDirection = direction
        replaceRoot(home, emptyList(), true)
      }
    }
    awaitView("Discover search action") {
      front.tree()
        .any { it.isShown && it.isLaidOut && getString(R.string.agents_search) == it.contentDescription }
    }
    onActivity { host ->
      search = host.button(R.string.agents_search) as ImageButton
      create = host.button(R.string.agent_create) as ImageButton
      assertSame(search.parent, create.parent)
      assertEquals(direction, search.layoutDirection)
      searchBounds = search.windowBounds()
      createBounds = create.windowBounds()
      val title = checkNotNull((search.parent as Actionbar).text(host.getString(R.string.agents_title)))
        .windowBounds()
      if (View.LAYOUT_DIRECTION_RTL == direction) {
        assertEquals(searchBounds.right, createBounds.left)
        assertEquals(createBounds.right, title.left)
      } else {
        assertEquals(title.right, createBounds.left)
        assertEquals(createBounds.right, searchBounds.left)
      }
      assertTrue(search.performClick())
      page = host.stack.currentActivity as SearchActivity
      assertEquals(Routes.AGENT_SEARCH, page.route)
      page.checkDurations()
      field = host.front.tree()
        .filterIsInstance<EditText>()
        .single()
      if (ValueAnimator.areAnimatorsEnabled()) {
        assertFalse(field.hasFocus())
      }
    }
    awaitView("agent-only search") { !search.isShown && field.hasFocus() }
    onActivity { host ->
      val close = host.button(R.string.chat_close_search) as ImageButton
      assertFalse(create.isShown)
      assertFalse(create.isEnabled)
      assertFalse(host.front.tree()
        .any { host.getString(R.string.agent_create) == it.contentDescription })
      assertFalse(host.front.tree()
        .any { it is ViewPager2 })
      assertEquals(host.getString(R.string.agents_search), field.hint.toString())
      assertEquals(1f, (close.drawable as SearchCloseDrawable).progress, 0f)
      assertEquals(searchBounds, close.windowBounds())
      assertTrue(field.windowBounds()
        .contains(createBounds))
      field.setText("query")
      assertSame(close, host.button(R.string.search_clear))
      assertTrue(close.performClick())
      assertTrue(field.text.isEmpty())
      assertSame(page, host.stack.currentActivity)
      assertSame(close, host.button(R.string.chat_close_search))
      assertTrue(close.performClick())
    }
    awaitView("Discover restored") { search.isShown && !field.isAttachedToWindow }
    onActivity { host ->
      assertSame(home, host.stack.currentActivity)
      assertEquals(searchBounds, search.windowBounds())
      assertTrue(create.isShown)
      assertTrue(create.isEnabled)
      assertEquals(createBounds, create.windowBounds())
      assertEquals(0f, (search.drawable as SearchCloseDrawable).progress, 0f)
      assertTrue(create.performClick())
      assertEquals(Routes.agentRoute(0), host.stack.routes.last())
    }
  }

  private fun SearchActivity.checkDurations() {
    assertEquals(620L, checkNotNull(linearTransitionMillis(opening = true)))
    assertEquals(320L, checkNotNull(linearTransitionMillis(opening = false)))
  }

  private fun View.windowBounds(): Rect {
    val location = IntArray(2)
    getLocationInWindow(location)
    return Rect(location[0], location[1], location[0] + width, location[1] + height)
  }
}
