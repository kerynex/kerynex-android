package io.github.kerynex.android.widgets

import android.animation.ValueAnimator
import android.view.*
import kotlin.math.max

internal class ZoomGesture(private val area: View, private val content: View, private val tap: () -> Unit) {
  private var motion: ValueAnimator? = null
  private var pinched = false

  private fun transform(scale: Float, x: Float, y: Float) {
    val dx = max(0f, (content.width * scale - area.width) / 2f)
    val dy = max(0f, (content.height * scale - area.height) / 2f)
    content.run {
      scaleX = scale
      scaleY = scale
      translationX = x.coerceIn(-dx, dx)
      translationY = y.coerceIn(-dy, dy)
    }
  }

  private fun zoom(scale: Float, x: Float, y: Float) {
    val factor = scale / content.scaleX
    transform(scale,
      content.translationX * factor + (x - area.width / 2f) * (1f - factor),
      content.translationY * factor + (y - area.height / 2f) * (1f - factor))
  }

  private val pinch = ScaleGestureDetector(area.context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
    override fun onScale(detector: ScaleGestureDetector): Boolean {
      zoom((content.scaleX * detector.scaleFactor).coerceIn(1f, 6f), detector.focusX, detector.focusY)
      return true
    }
  })
    .apply { this.isQuickScaleEnabled = false }

  private val touch = GestureDetector(area.context, object : GestureDetector.SimpleOnGestureListener() {
    override fun onDown(event: MotionEvent) = true
    override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
      if (!pinched && area.isShown) {
        tap()
      }
      return true
    }

    override fun onDoubleTap(event: MotionEvent): Boolean {
      val x = event.x
      val y = event.y
      motion?.cancel()
      motion = ValueAnimator.ofFloat(content.scaleX, if (1.01f < content.scaleX) 1f else 2.5f)
        .apply {
          this.duration = 230
          this.addUpdateListener { zoom(it.animatedValue as Float, x, y) }
          this.start()
        }
      return true
    }

    override fun onScroll(first: MotionEvent?, current: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
      if (!pinch.isInProgress && !pinched) {
        transform(content.scaleX, content.translationX - distanceX, content.translationY - distanceY)
      }
      return true
    }
  })

  init {
    area.setOnTouchListener { _, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN         -> {
          motion?.cancel()
          pinched = false
        }
        MotionEvent.ACTION_POINTER_DOWN -> pinched = true
      }
      pinch.onTouchEvent(event)
      touch.onTouchEvent(event)
      true
    }
  }

  fun stop() {
    motion?.cancel()
    area.setOnTouchListener(null)
  }
}
