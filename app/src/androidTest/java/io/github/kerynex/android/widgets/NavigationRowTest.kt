package io.github.kerynex.android.widgets

import android.graphics.RectF
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import io.github.kerynex.android.R
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.button
import io.github.kerynex.android.front
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.chat.ChatActivity
import io.github.kerynex.android.onHost
import io.github.kerynex.android.onMain
import io.github.kerynex.android.stack
import io.github.kerynex.android.tree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationRowTest {
  @Test
  fun backDrawableAlignsWithProfile() = checkAlignment(View.LAYOUT_DIRECTION_LTR)

  @Test
  fun backDrawableAlignsWithProfileInRtl() = checkAlignment(View.LAYOUT_DIRECTION_RTL)

  @Test
  fun chatAndSelectionShareOneShadowOutsideTheHeaderFrame() = onHost {
    onActivity { it.navigate(Routes.chatRoute("920001000009")) }
    awaitView("chat header") { stack.currentActivity is ChatActivity && front.isLaidOut && 1f == front.alpha }
    onActivity { host ->
      val heading = host.button(R.string.chat_more_actions).parent as LinearLayout
      val header = heading.parent as FrameLayout
      val selection = header.getChildAt(1)
      header.checkSurface()
      assertEquals(0f, heading.elevation, 0f)
      assertEquals(0f, selection.elevation, 0f)
      assertTrue((header.parent as View).height > header.bottom)
    }
  }

  private fun View.checkSurface() {
    assertEquals(4.dpf, elevation, 0f)
    assertEquals(255, checkNotNull(background).alpha)
  }

  private fun checkAlignment(direction: Int) = onMain { context ->
    val profile = context.top(context.getString(R.string.user_profile_title), {})
    val custom = context.navigationRow()
    custom.putBack {}
    custom.grow(context.label(context.getString(R.string.search_placeholder)))
    val profileCenter = profile.checkBack(direction)
    val customCenter = custom.checkBack(direction)
    assertEquals(profileCenter, customCenter, 0f)
  }

  private fun LinearLayout.checkBack(direction: Int): Float {
    checkSurface()
    layoutDirection = direction
    measure(View.MeasureSpec.makeMeasureSpec(360.dpi, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
    layout(0, 0, measuredWidth, measuredHeight)
    assertEquals(58.dpi, height)
    val arrow = tree()
      .filterIsInstance<ImageButton>()
      .single()
    assertTrue(arrow.isClickable)
    assertTrue(48.dpi <= arrow.width)
    assertTrue(48.dpi <= arrow.height)
    // ImageView positions its drawable within the padded touch target using its image matrix.
    val bounds = RectF(arrow.drawable.bounds)
    arrow.imageMatrix.mapRect(bounds)
    bounds.offset(arrow.x + arrow.paddingLeft, arrow.y + arrow.paddingTop)
    val start = if (View.LAYOUT_DIRECTION_RTL == direction) width - bounds.right else bounds.left
    assertEquals(16.dpi.toFloat(), start, 1f)
    assertEquals(24.dpi.toFloat(), bounds.width(), 1f)
    assertEquals(height / 2f, bounds.centerY(), 1f)
    return bounds.centerY()
  }
}
