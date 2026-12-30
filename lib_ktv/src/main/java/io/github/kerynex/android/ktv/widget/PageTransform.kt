package io.github.kerynex.android.ktv.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import kotlin.math.roundToInt

private fun View.boundsIn(host: View): Rect {
  val point = IntArray(2)
  val offset = IntArray(2)
  host.getLocationInWindow(offset)
  getLocationInWindow(point)
  val x = point[0] - offset[0]
  val y = point[1] - offset[1]
  return Rect(x, y, x + width, y + height)
}

internal class PageAnchor private constructor(val view: View, val bounds: Rect, val visible: Rect) {
  fun snapshotFor(target: View?, opening: Boolean): Bitmap? {
    if (null != target && (0 >= target.width || 0 >= target.height)) {
      return null
    }
    val content = when {
      null == target                                -> view
      opening || target is TextureView              -> view
      target is ViewGroup && 0 == target.childCount -> view
      else                                          -> target
    }
    // A custom child may contain a hardware bitmap that cannot draw onto a software canvas.
    return runCatching {
      Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
        .also { content.draw(Canvas(it)) }
    }
      .getOrNull()
  }

  companion object {
    fun capture(host: ActivityLayout, view: View?): PageAnchor? {
      if (null == view || !view.isAttachedToWindow || !view.isShown || 0 >= view.width || 0 >= view.height) {
        return null
      }
      val visible = Rect()
      if (!view.getLocalVisibleRect(visible) || visible.isEmpty) {
        return null
      }
      val bounds = view.boundsIn(host)
      visible.offset(bounds.left, bounds.top)
      return PageAnchor(view, bounds, visible)
    }
  }
}

internal class PageTransform(
  private val host: ActivityLayout,
  private val page: View,
  anchor: PageAnchor,
  private val target: View?,
  private val opening: Boolean,
  snapshot: Bitmap?
) {
  private val pill = null == snapshot
  private val source = anchor.view
  private val sourceAlpha = source.alpha
  private val targetAlpha = target?.alpha ?: 1f
  private val oldOutline = page.outlineProvider
  private val oldClip = page.clipToOutline
  private val origin = if (null != target) anchor.bounds else anchor.visible
  private val destination = target?.boundsIn(host)
  private val crop = Rect()
  private var radius = 0f
  private val ghost: ImageView?
  private var arrived = false
  private val outline = object : ViewOutlineProvider() {
    override fun getOutline(view: View, outline: Outline) {
      outline.setRoundRect(crop, radius)
    }
  }

  init {
    if (null != target) {
      ghost = ImageView(host.context)
        .apply {
          setImageBitmap(snapshot)
          this.scaleType = ImageView.ScaleType.FIT_CENTER
          host.overlay.add(this)
        }
      target.alpha = 0f
    } else {
      origin.offset(-page.left, -page.top)
      page.run {
        outlineProvider = outline
        clipToOutline = true
      }
      ghost = snapshot?.let { rowOverlay(anchor.bounds, it) }
    }
    source.alpha = 0f
  }

  // Keep the row at its native size inside the expanding surface. The page clips its own overlay.
  private fun rowOverlay(bounds: Rect, snapshot: Bitmap): ImageView? {
    val container = page as? ViewGroup ?: return null
    val image = ImageView(host.context)
    image.run {
      val surface = page.background as? ColorDrawable
      if (null != surface) {
        setBackgroundColor(surface.color)
      }
      scaleType = ImageView.ScaleType.MATRIX
      setImageBitmap(snapshot)
      imageMatrix = Matrix()
        .apply { setTranslate((bounds.left - page.left).toFloat(), (bounds.top - page.top).toFloat()) }
      layout(0, 0, page.width, page.height)
    }
    container.overlay.add(image)
    return image
  }

  fun setProgress(t: Float) {
    val end = destination
    if (null != end) {
      arrived = if (opening) 1f == t else 0f == t
      page.alpha = t
      fun lerp(from: Int, to: Int) = (from + (to - from) * t).roundToInt()
      ghost?.layout(lerp(origin.left, end.left), lerp(origin.top, end.top), lerp(origin.right, end.right), lerp(origin.bottom, end.bottom))
      return
    }

    val remaining = 1f - t
    crop.set(
      (origin.left * remaining).roundToInt(),
      (origin.top * remaining).roundToInt(),
      page.width - ((page.width - origin.right) * remaining).roundToInt(),
      page.height - ((page.height - origin.bottom) * remaining).roundToInt()
    )
    radius = if (pill) remaining * origin.height() / 2f else 0f
    page.invalidateOutline()
    ghost?.alpha = (1f - t / 0.58f).coerceAtLeast(0f)
  }

  // A newly bound avatar may be waiting for its cached image. Bridge the last frame as it loads.
  private fun handOff(image: ImageView, container: ViewGroup) {
    image.layout(0, 0, container.width, container.height)
    container.overlay.add(image)
    image.animate()
      .alpha(0f)
      .setStartDelay(100L)
      .setDuration(160L)
      .withEndAction {
        container.overlay.remove(image)
        image.setImageDrawable(null)
      }
      .start()
  }

  fun finish() {
    source.alpha = sourceAlpha
    target?.alpha = targetAlpha
    ghost?.let { image ->
      if (null == target) {
        (page as ViewGroup).overlay.remove(image)
      } else {
        host.overlay.remove(image)
        if (arrived && target is ViewGroup && source is ViewGroup) {
          handOff(image, if (opening) target else source)
          return@let
        }
      }
      image.setImageDrawable(null)
    }
    page.run {
      outlineProvider = oldOutline
      clipToOutline = oldClip
      alpha = 1f
    }
  }
}
