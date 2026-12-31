package io.github.kerynex.android.widgets

import android.graphics.RectF
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.onMain
import io.github.kerynex.android.tree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationRowTest {
  @Test
  fun backDrawableAlignsWithProfile() = checkAlignment(View.LAYOUT_DIRECTION_LTR)

  @Test
  fun backDrawableAlignsWithProfileInRtl() = checkAlignment(View.LAYOUT_DIRECTION_RTL)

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
