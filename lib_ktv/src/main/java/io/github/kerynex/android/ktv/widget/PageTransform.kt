package io.github.kerynex.android.ktv.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import io.github.kerynex.android.ktv.dpf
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

// A photo may occupy only part of its view (unknown metadata, rotation, or a tall screenshot).
private fun ImageView.imageArea(): Rect? {
  val content = drawable ?: return null
  val area = RectF(content.bounds)
  imageMatrix.mapRect(area)
  area.offset(paddingLeft.toFloat(), paddingTop.toFloat())
  if (!area.intersect(0f, 0f, width.toFloat(), height.toFloat())) {
    return null
  }
  val pixels = Rect()
  area.round(pixels)
  return pixels.takeUnless { it.isEmpty }
}

private fun ImageView.photoBoundsIn(host: View): Rect {
  val frame = boundsIn(host)
  val area = imageArea() ?: return frame
  // getLocationInWindow already accounts for pan and pivot. Scale only the local offsets.
  return Rect(
    frame.left + (area.left * scaleX).roundToInt(),
    frame.top + (area.top * scaleY).roundToInt(),
    frame.left + (area.right * scaleX).roundToInt(),
    frame.top + (area.bottom * scaleY).roundToInt()
  )
}

internal class PageSnapshot(val bitmap: Bitmap, val photoBounds: Rect? = null)

internal class PageAnchor private constructor(val view: View, val bounds: Rect, val visible: Rect) {
  fun snapshotFor(target: View?, opening: Boolean): PageSnapshot? {
    if (null != target && (0 >= target.width || 0 >= target.height)) {
      return null
    }
    // A custom child may contain a hardware bitmap that cannot draw onto a software canvas.
    return runCatching {
      if (view is ImageView && target is ImageView && ImageView.ScaleType.FIT_CENTER == view.scaleType) {
        val area = view.imageArea() ?: return null
        val preview = if (opening) null else target.imageArea()
        val bitmap = if (null == preview) snapshot(view, area) else snapshot(target, preview)
        area.offset(bounds.left, bounds.top)
        PageSnapshot(bitmap, area)
      } else {
        val content = when {
          null == target                                -> view
          opening || target is TextureView              -> view
          target is ViewGroup && 0 == target.childCount -> view
          else                                          -> target
        }
        PageSnapshot(snapshot(content, Rect(0, 0, content.width, content.height)))
      }
    }
      .getOrNull()
  }

  private fun snapshot(content: View, area: Rect): Bitmap {
    val bitmap = Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.translate(-area.left.toFloat(), -area.top.toFloat())
    content.draw(canvas)
    return bitmap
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
  snapshot: PageSnapshot?,
  private val rowTint: Int?
) {
  private val pill = null == snapshot
  private val source = anchor.view
  private val sourceAlpha = source.alpha
  private val targetAlpha = target?.alpha ?: 1f
  private val oldOutline = page.outlineProvider
  private val oldClip = page.clipToOutline
  private val oldTranslationY = page.translationY
  private val oldTranslationZ = page.translationZ
  private val rowRadius = 14.dpf
  private val rowLift = 1.dpf
  private val origin = snapshot?.photoBounds ?: if (null != target) anchor.bounds else anchor.visible
  private val destination: Rect?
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
      destination = if (target is ImageView && null != snapshot?.photoBounds) {
        // The thumbnail is an owned copy, safe to display until the full image is decoded.
        if (opening && null == target.drawable) {
          target.setImageBitmap(snapshot.bitmap)
        }
        target.photoBoundsIn(host)
      } else {
        target.boundsIn(host)
      }
      ghost = ImageView(host.context)
        .apply {
          setImageBitmap(snapshot?.bitmap)
          this.scaleType = ImageView.ScaleType.FIT_CENTER
          host.overlay.add(this)
        }
      target.alpha = 0f
    } else {
      destination = null
      origin.offset(-page.left, -page.top)
      page.run {
        outlineProvider = outline
        clipToOutline = true
      }
      ghost = snapshot?.let { rowOverlay(anchor.bounds, it.bitmap) }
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
      if (null != rowTint) {
        foreground = ColorDrawable(rowTint)
          .apply { this.alpha = 0 }
      }
      scaleType = ImageView.ScaleType.MATRIX
      setImageBitmap(snapshot)
      imageMatrix = Matrix()
        .apply { setTranslate((bounds.left - page.left).toFloat(), (bounds.top - page.top - origin.top).toFloat()) }
      layout(0, 0, page.width, page.height)
    }
    container.overlay.add(image)
    return image
  }

  fun setProgress(t: Float, closingTime: Float?) {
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
    if (pill) {
      radius = remaining * origin.height() / 2f
    } else {
      // Carry the content with the top edge so both the chat and the returning row travel
      // toward the tapped position. Keep the outline local to that moving surface.
      page.translationY = oldTranslationY + crop.top
      crop.offset(0, -crop.top)
      page.translationZ = oldTranslationZ + rowLift * (minOf(t, remaining) / 0.2f).coerceIn(0f, 1f)
      val focus = if (null == closingTime) {
        minOf(1f, t / 0.06f, remaining / 0.5f)
      } else {
        minOf(1f, closingTime / 0.34f, (1f - closingTime) / 0.28f)
      }
      radius = rowRadius * focus
      ghost?.let { image ->
        // Finish fading the chat before revealing the row, even after its edges have settled.
        val surface = if (null == closingTime) remaining / 0.66f else closingTime / 0.34f
        val row = if (null == closingTime) 1f - t / 0.34f else (closingTime - 0.34f) / 0.66f
        image.foreground?.alpha = (18f * focus).roundToInt()
        image.imageAlpha = (255f * row.coerceIn(0f, 1f)).roundToInt()
        image.alpha = surface.coerceIn(0f, 1f)
      }
    }
    page.invalidateOutline()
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
    if (null == target && !pill) {
      page.translationY = oldTranslationY
      page.translationZ = oldTranslationZ
    }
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
