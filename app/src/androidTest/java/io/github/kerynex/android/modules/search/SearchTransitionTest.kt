package io.github.kerynex.android.modules.search

import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.doOnPreDraw
import io.github.kerynex.android.R
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.front
import io.github.kerynex.android.ktv.base.VirtualActivity
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.onHost
import io.github.kerynex.android.stack
import io.github.kerynex.android.text
import io.github.kerynex.android.tree
import io.github.kerynex.android.widgets.press
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class SearchTransitionTest {
  private class Messages : VirtualActivity() {
    override val route = "messages"
    lateinit var header: MessageSearchHeader

    override fun onCreate(): View {
      header = MessageSearchHeader(context)
      header.pill.press(context.colors.surfaceVariant, 30) {
        presentActivity(SearchActivity(usersFirst = false, source = header))
      }
      return FrameLayout(context)
        .apply { addView(header.root, MATCH_PARENT, WRAP_CONTENT) }
    }
  }

  private data class Frame(
    val sourceStart: Int,
    val promptStart: Int,
    val inputStart: Int,
    val sourceBaseline: Int,
    val promptBaseline: Int,
    val opacity: Float
  )

  @Test
  fun promptOpensAndClosesOnTheMessagesPill() = checkAlignment(View.LAYOUT_DIRECTION_LTR)

  @Test
  fun promptOpensAndClosesOnTheMirroredPill() = checkAlignment(View.LAYOUT_DIRECTION_RTL)

  private fun checkAlignment(direction: Int) = onHost {
    assumeTrue(ValueAnimator.areAnimatorsEnabled())
    val messages = Messages()
    var firstFrame: Frame? = null
    lateinit var prompt: TextView
    onActivity { host ->
      host.stack.run {
        close()
        layoutDirection = direction
        bind(messages, emptyList())
        start()
      }
    }
    awaitView("measured search header") { messages.header.pill.isLaidOut && 0 < messages.header.offset }
    onActivity { host ->
      val pill = messages.header.pill
      assertEquals(direction, pill.layoutDirection)
      assertTrue(pill.performClick())
      val page = host.front
      prompt = checkNotNull(page.text(host.getString(R.string.search_placeholder)))
      val input = page.tree()
        .filterIsInstance<EditText>()
        .single()
      // Run after the stack's own pre-draw callback at progress zero, before a frame can advance.
      page.doOnPreDraw {
        firstFrame = Frame(pill.textStart(), prompt.textStart(), input.textStart(),
          pill.baselineInWindow(), prompt.baselineInWindow(), prompt.alpha)
      }
    }
    awaitView("first search frame") { null != firstFrame }
    val frame = checkNotNull(firstFrame)
    assertEquals(1f, frame.opacity, 0f)
    assertEquals(frame.sourceStart, frame.promptStart)
    assertEquals(frame.promptStart, frame.inputStart)
    assertTrue(1 >= abs(frame.sourceBaseline - frame.promptBaseline))

    awaitView("search expanded") { !messages.header.pill.isShown }
    var closed = false
    onActivity { host ->
      assertTrue(host.stack.onBackPressed())
      host.stack.afterPageMotion { closed = true }
    }
    awaitView("search collapsed") { closed }
    onActivity {
      // The overlay is detached now. Both headers use the same page origin.
      val pill = messages.header.pill
      assertEquals(1f, pill.alpha, 0f)
      assertEquals(1f, prompt.alpha, 0f)
      assertEquals(pill.x, prompt.x, 0f)
      assertEquals(pill.width, prompt.width)
    }
  }

  private fun TextView.textStart(): Int {
    val location = IntArray(2)
    getLocationInWindow(location)
    val start = if (View.LAYOUT_DIRECTION_RTL == layoutDirection) width - compoundPaddingStart else compoundPaddingStart
    return location[0] + start
  }

  private fun TextView.baselineInWindow(): Int {
    val location = IntArray(2)
    getLocationInWindow(location)
    return location[1] + baseline
  }
}
