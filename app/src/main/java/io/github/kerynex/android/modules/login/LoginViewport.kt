package io.github.kerynex.android.modules.login

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import io.github.kerynex.android.ktv.dpi

internal class LoginViewport(context: Context, attrs: AttributeSet?, style: Int, res: Int) : FrameLayout(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val available = MeasureSpec.getSize(widthMeasureSpec)
    // Allow a 430dp card between the group's two 22dp margins.
    val width = minOf(available, 474.dpi)
    super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
    setMeasuredDimension(available, measuredHeight)
  }

  override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
    val content = getChildAt(0) ?: return
    val x = (width - content.measuredWidth) / 2
    // When the IME takes the spare space, the whole group can still scroll from its top edge.
    val y = ((height - content.measuredHeight) / 2 - 64.dpi).coerceAtLeast(0)
    content.layout(x, y, x + content.measuredWidth, y + content.measuredHeight)
  }
}
