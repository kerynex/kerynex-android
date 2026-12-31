package io.github.kerynex.android.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import kotlin.math.hypot

// Each page owns its bar. The host already applies the system bar insets.
internal class Actionbar(context: Context, attrs: AttributeSet?, defStyleAttr: Int, defStyleRes: Int) :
  LinearLayout(context, attrs, defStyleAttr, defStyleRes) {
  constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : this(context, attrs, defStyleAttr, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  private val mask = Path()
  private var anchor: View? = null
  private var reveal = 1f

  init {
    orientation = HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    isBaselineAligned = false
    setPaddingRelative(0, 0, 8.dpi, 0)
    actionBarSurface()
  }

  fun content(view: View) {
    put(view, 0, MATCH_PARENT, 1f)
  }

  fun action(button: ImageButton) {
    button.scaleType = ImageView.ScaleType.CENTER
    put(button, 48.dpi, 48.dpi)
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val height = MeasureSpec.makeMeasureSpec(TOP_BAR_HEIGHT.dpi, MeasureSpec.EXACTLY)
    super.onMeasure(widthMeasureSpec, height)
  }

  fun revealFrom(button: View, fraction: Float) {
    anchor = if (1f > fraction) button else null
    reveal = fraction
    invalidate()
  }

  override fun draw(canvas: Canvas) {
    val origin = anchor
    if (null == origin) {
      super.draw(canvas)
      return
    }
    if (0f >= reveal) {
      return
    }
    val x = origin.left + origin.width * .5f
    val y = origin.top + origin.height * .5f
    val radius = hypot(maxOf(x, width - x), maxOf(y, height - y))
    // Cover the old icon from the first frame, even while the new path is changing shape.
    val start = 16.dpf
    mask.rewind()
    mask.addCircle(x, y, start + (radius - start) * reveal, Path.Direction.CW)
    val saved = canvas.save()
    canvas.clipPath(mask)
    super.draw(canvas)
    canvas.restoreToCount(saved)
  }
}
