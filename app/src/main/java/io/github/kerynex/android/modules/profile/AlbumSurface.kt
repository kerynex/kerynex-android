package io.github.kerynex.android.modules.profile

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.box
import kotlin.math.abs
import kotlin.math.roundToInt

// Keep the grid measured at its final height. Nested pre-scroll gives the sheet first
// use of an upward drag and hands the remaining distance to the grid in the same frame.
internal class AlbumSurface(context: Context, attrs: AttributeSet?, style: Int, res: Int) : FrameLayout(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  private val shape = context.box(context.colors.surfaceVariant, 28)
  private val easing = PathInterpolator(.2f, 0f, 0f, 1f)
  private var motion: ValueAnimator? = null
  private var rest = 0
  private var offset = 0
  private var fraction = 0f
  private var draggable = false
  private var rewind: () -> Unit = {}

  init {
    background = shape
    clipToOutline = true
    isClickable = true
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    stop()
    val collapsed = 0 == rest || 0 < offset
    rest = if (480.dpi > h) minOf(24.dpi, h) else h * 36 / 100
    offset = if (collapsed) rest else 0
    position()
  }

  fun reveal(amount: Float, interactive: Boolean) {
    fraction = amount
    draggable = interactive
    if (0f == amount) {
      offset = rest
    }
    position()
  }

  private fun position() {
    translationY = height - (height - offset) * fraction
    shape.cornerRadius = 28.dpf * offset / rest.coerceAtLeast(1)
  }

  private fun move(dy: Int): Int {
    val start = offset
    offset = (offset - dy).coerceIn(0, rest)
    if (start != offset) {
      position()
    }
    return start - offset
  }

  private fun settle(expand: Boolean) {
    stop()
    val end = if (expand) 0 else rest
    if (end == offset) {
      return
    }
    if (!expand) {
      rewind()
    }
    motion = ValueAnimator.ofInt(offset, end).apply {
      this.duration = 220L
      this.interpolator = easing
      this.addUpdateListener {
        this@AlbumSurface.offset = it.animatedValue as Int
        position()
      }
      this.start()
    }
  }

  fun stop() {
    motion?.cancel()
    motion = null
  }

  fun collapse(): Boolean {
    if (!draggable || offset == rest) {
      return false
    }
    settle(false)
    return true
  }

  override fun onStartNestedScroll(child: View, target: View, axes: Int): Boolean {
    if (0 == (axes and View.SCROLL_AXIS_VERTICAL)) {
      return false
    }
    stop()
    return true
  }

  override fun onNestedPreScroll(target: View, dx: Int, dy: Int, consumed: IntArray) {
    if (!draggable) {
      consumed[1] = dy
    } else if (0 < dy || !target.canScrollVertically(-1)) {
      consumed[1] = move(dy)
    }
  }

  override fun onNestedScroll(target: View, dxConsumed: Int, dyConsumed: Int, dxUnconsumed: Int, dyUnconsumed: Int) {
    if (draggable && 0 > dyUnconsumed) {
      move(dyUnconsumed)
    }
  }

  override fun onNestedPreFling(target: View, velocityX: Float, velocityY: Float): Boolean {
    if (!draggable) {
      return true
    }
    if (0 < offset || 0f > velocityY && !target.canScrollVertically(-1)) {
      settle(0f < velocityY)
      return true
    }
    return false
  }

  override fun onStopNestedScroll(target: View) {
    super.onStopNestedScroll(target)
    if (draggable && !(motion?.isRunning ?: false)) {
      settle(offset * 2 < rest)
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  fun attachHeader(title: View, scrollToTop: () -> Unit) {
    rewind = scrollToTop
    val slop = ViewConfiguration.get(context).scaledTouchSlop
    var down = 0f
    var last = 0f
    var dragging = false
    title.setOnClickListener {
      if (draggable) {
        settle(0 < offset)
      }
    }
    title.setOnTouchListener { view, event ->
      if (!draggable) {
        return@setOnTouchListener false
      }
      val y = event.rawY
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN   -> {
          stop()
          down = y
          last = y
          dragging = false
        }
        MotionEvent.ACTION_MOVE   -> {
          if (!dragging && slop < abs(y - down)) {
            dragging = true
            if (y > down) {
              rewind()
            }
          }
          if (dragging) {
            move((last - y).roundToInt())
            last = y
          }
        }
        MotionEvent.ACTION_UP     -> {
          if (dragging) {
            settle(offset * 2 < rest)
          } else {
            view.performClick()
          }
        }
        MotionEvent.ACTION_CANCEL -> settle(offset * 2 < rest)
      }
      true
    }
  }
}
