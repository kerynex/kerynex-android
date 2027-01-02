package io.github.kerynex.android.modules.chat

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import io.github.kerynex.android.ktv.dpf
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// Only geometry and palette colors survive the transition. No text, images or view snapshots.
internal class BubbleBursts(private val viewport: ViewGroup) {
  private val active = mutableSetOf<Foam>()
  internal val size get() = active.size
  internal val particles get() = active.sumOf { it.count }

  fun remove(bubble: MessageBubble, fill: Int, edge: Int) {
    if (bubble.visibility != View.VISIBLE) return
    val area = Rect(0, 0, bubble.width, bubble.height)
    viewport.offsetDescendantRectToMyCoords(bubble, area)
    bubble.visibility = View.INVISIBLE
    if (active.size >= 4 || !ValueAnimator.areAnimatorsEnabled() || !viewport.isShown ||
      !area.intersect(0, 0, viewport.width, viewport.height)) return
    // Bound work across the entire viewport. Never spawn new particles mid-flight.
    val budget = 64 / (active.size + 1)
    active.forEach { it.limit(budget) }
    val foam = Foam(area, fill, edge, budget)
    active.add(foam)
    val reach = 80.dpf.toInt()
    foam.setBounds(area.left - reach, area.top - reach - 32.dpf.toInt(), area.right + reach, area.bottom + reach)
    viewport.overlay.add(foam)
    foam.start {
      active.remove(foam)
      viewport.overlay.remove(foam)
    }
  }

  fun cancel() {
    active.toList().forEach { it.cancel() }
  }
}

private class Foam(area: Rect, fill: Int, rim: Int, budget: Int) : Drawable() {
  private class Drop(val x: Float, val y: Float, val vx: Float, val vy: Float, val radius: Float, val delay: Float)

  private val inside = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
  private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = rim
    style = Paint.Style.STROKE
  }
  private val clock = ValueAnimator.ofFloat(0f, 1f)
  private val density = 1.dpf
  private val drops = Array((area.width() * area.height() / (180f * density * density)).toInt().coerceIn(16, budget)) {
    val x = Random.nextFloat()
    val y = Random.nextFloat()
    val angle = Random.nextFloat() * 6.283185f
    val speed = (14f + Random.nextFloat() * 36f) * density
    Drop(area.left + x * area.width(), area.top + y * area.height(),
      (x - .5f) * 36.dpf + cos(angle) * speed,
      (y - .5f) * 24.dpf + sin(angle) * speed - 42.dpf,
      (2f + Random.nextFloat() * 6f) * density, .22f * x)
  }
  var count = drops.size
    private set
  private var fraction = 0f
  private var opacity = 255

  fun limit(maximum: Int) {
    count = minOf(count, maximum)
  }

  fun start(done: () -> Unit) {
    clock.duration = 440L
    clock.interpolator = LinearInterpolator()
    clock.addUpdateListener {
      fraction = it.animatedFraction
      invalidateSelf()
    }
    clock.addListener(object : AnimatorListenerAdapter() {
      override fun onAnimationEnd(animation: Animator) {
        clock.removeAllUpdateListeners()
        clock.removeAllListeners()
        done()
      }
    })
    clock.start()
  }

  fun cancel() = clock.cancel()

  override fun draw(canvas: Canvas) {
    for (i in 0 until count) {
      val drop = drops[i]
      val t = ((fraction - drop.delay) / (1f - drop.delay)).coerceIn(0f, 1f)
      val x = drop.x + drop.vx * t
      val y = drop.y + drop.vy * t + 24f * density * t * t
      val radius = drop.radius * (1f + .5f * sin(t * 3.141593f)) * (1f - t * t)
      inside.alpha = (opacity * (1f - t) * (1f - t)).roundToInt()
      canvas.drawCircle(x, y, radius, inside)
      ring.strokeWidth = density * (1f - .6f * t)
      ring.alpha = (opacity * .6f * (1f - t)).roundToInt()
      canvas.drawCircle(x, y, radius, ring)
    }
  }

  override fun setAlpha(alpha: Int) { opacity = alpha }
  override fun setColorFilter(colorFilter: ColorFilter?) {
    inside.colorFilter = colorFilter
    ring.colorFilter = colorFilter
  }
  @Deprecated("Deprecated in Android")
  override fun getOpacity() = PixelFormat.TRANSLUCENT
}
