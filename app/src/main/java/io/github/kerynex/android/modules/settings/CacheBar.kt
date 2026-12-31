package io.github.kerynex.android.modules.settings

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.core.graphics.withSave
import io.github.kerynex.android.core.CacheKind
import kotlin.math.roundToLong

internal class CacheAmounts {
  val values = LongArray(CacheKind.entries.size)
  private val from = LongArray(values.size)
  private val destination = LongArray(values.size)
  var scale = 0L
    private set

  fun target(sizes: Map<CacheKind, Long>) {
    values.copyInto(from)
    for (kind in CacheKind.entries) {
      destination[kind.ordinal] = sizes[kind] ?: 0L
    }
    val total = destination.sum()
    scale = if (0L < total) total else from.sum()
  }

  fun advance(fraction: Float) {
    for (index in values.indices) {
      val distance = destination[index] - from[index]
      val change = (distance * fraction.toDouble())
        .roundToLong()
      values[index] = from[index] + change
    }
  }
}

internal class CacheBar(private val track: Int, private val colors: IntArray, private val amounts: CacheAmounts) : Drawable() {
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
  private val clip = Path()
  private var barAlpha = 255

  override fun onBoundsChange(bounds: android.graphics.Rect) {
    val width = bounds.width()
      .toFloat()
    val height = bounds.height()
      .toFloat()
    val radius = height / 2f
    clip.rewind()
    clip.addRoundRect(0f, 0f, width, height, radius, radius, Path.Direction.CW)
  }

  override fun draw(canvas: Canvas) {
    val width = bounds.width()
      .toFloat()
    val height = bounds.height()
      .toFloat()
    val scale = maxOf(1L, amounts.scale, amounts.values.sum())
    canvas.withSave {
      translate(bounds.left.toFloat(), bounds.top.toFloat())
      clipPath(clip)
      paint.color = track
      paint.alpha = barAlpha
      drawRect(0f, 0f, width, height, paint)
      var used = 0L
      var start = 0f
      for (index in amounts.values.indices) {
        used += amounts.values[index]
        val end = width * used / scale
        if (start < end) {
          paint.color = colors[index]
          paint.alpha = barAlpha
          drawRect(start, 0f, end, height, paint)
        }
        start = end
      }
    }
  }

  override fun setAlpha(alpha: Int) {
    barAlpha = alpha
    invalidateSelf()
  }

  override fun setColorFilter(colorFilter: ColorFilter?) {
    paint.colorFilter = colorFilter
    invalidateSelf()
  }

  @Deprecated("Deprecated in Android")
  override fun getOpacity() = PixelFormat.TRANSLUCENT
}
