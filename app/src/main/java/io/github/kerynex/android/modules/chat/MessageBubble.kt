package io.github.kerynex.android.modules.chat

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.column
import io.github.kerynex.android.widgets.pad

internal class MessageBubble(context: Context, attrs: AttributeSet?, style: Int, res: Int) : FrameLayout(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  var remoteId: Long? = null
  val body: LinearLayout = context.column()
  private var receipt: View? = null
  private var inset = 0
  private val gap = 6.dpi

  fun bind(own: Boolean, status: View?) {
    val radius = 16.dpf
    val tail = 4.dpf
    val right = own == (LAYOUT_DIRECTION_LTR == resources.configuration.layoutDirection)
    val leftRadius = if (right) radius else tail
    val rightRadius = if (right) tail else radius
    background = GradientDrawable()
      .apply {
        this.setColor(if (own) context.colors.primaryContainer else context.colors.surface)
        this.cornerRadii = floatArrayOf(radius, radius, radius, radius, rightRadius, rightRadius, leftRadius, leftRadius)
      }
    elevation = 1.dpf
    when (body.getChildAt(0)) {
      is MessageThumbnail -> pad(4, 4)
      is VoiceMessageView -> pad(12, 2)
      else                -> pad(12, 10)
    }
    addView(body)
    receipt = status
    if (null != status) {
      addView(status)
    }
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val horizontal = paddingLeft + paddingRight
    val available = maxOf(0, resolveSize(440.dpi + horizontal, widthMeasureSpec) - horizontal)
    val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
    val status = receipt
    status?.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST), free)
    val tickWidth = status?.measuredWidth ?: 0
    val tickHeight = status?.measuredHeight ?: 0
    val single = if (1 == body.childCount) body.getChildAt(0) else null
    // A voice waveform can shrink to reserve the delivery indicator even on small displays.
    val reserved = if (single is VoiceMessageView && null != status) tickWidth + gap else 0
    body.measure(MeasureSpec.makeMeasureSpec(maxOf(0, available - reserved), MeasureSpec.AT_MOST), free)
    val together = body.measuredWidth + gap + tickWidth
    val short = single is VoiceMessageView || single is TextView && 1 == single.lineCount
    val inline = null != status && short && together <= available
    inset = if (null != status && single is MessageThumbnail &&
      body.measuredWidth >= tickWidth + 2 * gap && body.measuredHeight >= tickHeight + 2 * gap) gap else 0
    val width = if (inline) together else maxOf(body.measuredWidth, tickWidth)
    val height = when {
      inline    -> maxOf(body.measuredHeight, tickHeight)
      0 < inset -> body.measuredHeight
      else      -> body.measuredHeight + tickHeight
    }
    setMeasuredDimension(
      resolveSize(width + horizontal, widthMeasureSpec),
      resolveSize(height + paddingTop + paddingBottom, heightMeasureSpec)
    )
  }

  override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
    val rtl = LAYOUT_DIRECTION_RTL == layoutDirection
    val start = if (rtl) width - paddingRight - body.measuredWidth else paddingLeft
    body.layout(start, paddingTop, start + body.measuredWidth, paddingTop + body.measuredHeight)
    val status = receipt ?: return
    val x = if (rtl) paddingLeft + inset else width - paddingRight - status.measuredWidth - inset
    val edge = height - paddingBottom - inset
    status.layout(x, edge - status.measuredHeight, x + status.measuredWidth, edge)
  }
}
