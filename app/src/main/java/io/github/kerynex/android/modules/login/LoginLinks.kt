package io.github.kerynex.android.modules.login

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.widgets.grow
import io.github.kerynex.android.widgets.put

internal class LoginLinks(context: Context, attrs: AttributeSet?, style: Int, res: Int) : LinearLayout(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  fun bind(start: TextView?, end: TextView) {
    gravity = Gravity.CENTER_VERTICAL
    if (null != start) {
      put(start)
    }
    grow(Space(context))
    put(end)
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    // Keep the gap out of the hit targets and give both captions room on narrow displays.
    if (3 == childCount) {
      val limit = ((MeasureSpec.getSize(widthMeasureSpec) - 8.dpi) / 2).coerceAtLeast(0)
      for (index in 0..2 step 2) {
        val link = getChildAt(index) as TextView
        if (limit != link.maxWidth) {
          link.maxWidth = limit
        }
      }
    }
    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
  }
}
