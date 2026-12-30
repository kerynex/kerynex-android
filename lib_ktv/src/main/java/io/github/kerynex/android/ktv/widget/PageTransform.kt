package io.github.kerynex.android.ktv.widget

import io.github.kerynex.android.ktv.dpf
import android.graphics.Outline
import android.graphics.Rect
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.graphics.Bitmap
import android.graphics.Canvas
import kotlin.math.roundToInt

internal class PageTransform(
  private val host: ActivityLayout,
  private val page: View,
  private val source: View?,
  private val target: View?,
  private val opening: Boolean
) {
  private val oldOutline = page.outlineProvider
  private val oldClip = page.clipToOutline
  private val oldElevation = page.elevation
  private val origin = source?.let(::bounds)
  private val crop = Rect()
  private var radius = 0f
  private var ghost: ImageView? = null
  private var destination: Rect? = null
  private val outline = object : ViewOutlineProvider() {
    override fun getOutline(view: View, outline: Outline) {
      outline.setRoundRect(crop, radius)
    }
  }

  private fun bounds(view: View): Rect {
    val point = IntArray(2)
    val offset = IntArray(2)
    host.getLocationInWindow(offset)
    view.getLocationInWindow(point)
    val x = point[0] - offset[0]
    val y = point[1] - offset[1]
    return Rect(x, y, x + view.width, y + view.height)
  }

  fun setProgress(t: Float) {
    if (null == origin || null == source || !page.isLaidOut) {
      page.alpha = if (page.isLaidOut) t else 0f
      return
    }
    fun lerp(from: Int, to: Int) = (from + (to - from) * t).roundToInt()
    if (null != target) {
      page.alpha = t
      if (!target.isLaidOut || 0 >= target.width || 0 >= target.height) {
        return
      }
      if (null == ghost) {
        destination = bounds(target)
        val snapshot = if (opening || target is android.view.TextureView) source else target
        ghost = ImageView(host.context)
          .apply {
            setImageBitmap(Bitmap.createBitmap(snapshot.width, snapshot.height, Bitmap.Config.ARGB_8888)
              .also { snapshot.draw(Canvas(it)) })
            this.scaleType = ImageView.ScaleType.FIT_CENTER
            host.overlay.add(this)
          }
        source.alpha = 0f
        target.alpha = 0f
      }
      val end = destination ?: return
      ghost?.layout(lerp(origin.left, end.left), lerp(origin.top, end.top), lerp(origin.right, end.right), lerp(origin.bottom, end.bottom))
      return
    }
    // Move the clipping window, leaving text and images at their native aspect ratios.
    val w = lerp(origin.width(), page.width)
    val h = lerp(origin.height(), page.height)
    val x = (page.width - w) / 2
    val y = (page.height - h) / 2
    crop.set(x, y, x + w, y + h)
    radius = minOf(30.dpf, origin.height() / 2f) * (1f - t)
    page.run {
      outlineProvider = outline
      clipToOutline = true
      invalidateOutline()
      translationX = (origin.centerX() - left - width / 2f) * (1f - t)
      translationY = (origin.centerY() - top - height / 2f) * (1f - t)
      elevation = 8.dpf * (1f - t)
      alpha = (t * 3f).coerceAtMost(1f)
    }
  }

  fun finish() {
    ghost?.let {
      host.overlay.remove(it)
      it.setImageDrawable(null)
      source?.alpha = 1f
      target?.alpha = 1f
    }
    page.run {
      translationX = 0f
      translationY = 0f
      elevation = oldElevation
      outlineProvider = oldOutline
      clipToOutline = oldClip
      alpha = 1f
    }
  }
}
