package io.github.kerynex.android.modules.theme

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.Shape
import android.os.Build
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import androidx.core.graphics.withScale
import androidx.core.view.OneShotPreDrawListener
import androidx.core.view.doOnPreDraw
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.widgets.ACTION_BAR_ELEVATION
import io.github.kerynex.android.widgets.MotionClock
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

private const val EXPAND_MS = 420L
private const val LEAD_MS = 56L
private const val MORPH_MS = 240f
private const val TOTAL_MS = EXPAND_MS + LEAD_MS

internal class ThemeReveal(private val stage: FrameLayout) : View.OnAttachStateChangeListener {
  private var overlay: ShapeDrawable? = null
  private var pending: OneShotPreDrawListener? = null
  private var motion: MotionClock.Track? = null
  private var applying = false

  val isRunning: Boolean get() = applying || null != overlay

  fun start(source: View, applyTheme: () -> Unit) {
    if (applying) {
      return
    }
    cancel()
    val width = stage.width
    val height = stage.height
    if (!ValueAnimator.areAnimatorsEnabled() || !source.isAttachedToWindow || !stage.isHardwareAccelerated || 0 >= width || 0 >= height) {
      applyTheme()
      return
    }
    val origin = IntArray(2)
    val offset = IntArray(2)
    source.getLocationInWindow(origin)
    stage.getLocationInWindow(offset)
    val x = (origin[0] - offset[0] + source.width / 2f).coerceIn(0f, width.toFloat())
    val y = (origin[1] - offset[1] + source.height / 2f).coerceIn(0f, height.toFloat())
    val retract = source.context.isNightMode
    val buttonId = source.id
    val icon = (source as? ImageView)?.drawable as? DayNightDrawable
    val outgoing = icon?.snapshot()
      ?.apply {
        val left = (x - intrinsicWidth / 2f).roundToInt()
        val top = (y - intrinsicHeight / 2f).roundToInt()
        this.setBounds(left, top, left + intrinsicWidth, top + intrinsicHeight)
      }
    val image = capture(icon)
    applying = true
    try {
      applyTheme()
    } finally {
      applying = false
    }
    if (null == image || !stage.isAttachedToWindow || retract == stage.context.isNightMode) {
      return
    }
    val frame = OutgoingFrame(image, x, y, width, height, stage.context.colors.primary, retract, outgoing)
    val cover = ShapeDrawable(frame)
      .apply { this.setBounds(0, 0, width, height) }
    overlay = cover
    stage.addOnAttachStateChangeListener(this)
    stage.overlay.add(cover)
    pending = stage.doOnPreDraw {
      pending = null
      if (width != stage.width || height != stage.height) {
        cancel()
        return@doOnPreDraw
      }
      val incoming = stage.findViewById<ImageView>(buttonId)?.drawable as? DayNightDrawable
      frame.incoming = incoming
      frame.advance(0f)
      val track = MotionClock.Track(TOTAL_MS, { progress ->
        frame.advance(progress)
        cover.invalidateSelf()
      }, { cancel() })
      motion = track
      track.play()
    }
  }

  private fun capture(icon: DayNightDrawable?): Snapshot? {
    val original = icon?.alpha ?: 0
    return try {
      // Only the button background belongs to the snapshot. Both copies of the icon morph live.
      icon?.alpha = 0
      if (Build.VERSION_CODES.Q <= Build.VERSION.SDK_INT) {
        recordFrame(stage)
      } else {
        val bitmap = Bitmap.createBitmap(stage.width, stage.height, Bitmap.Config.ARGB_8888)
        drawFrame(stage, Canvas(bitmap))
        Snapshot { canvas -> canvas.drawBitmap(bitmap, 0f, 0f, null) }
      }
    } catch (x: Throwable) {
      // A failed snapshot must not prevent the preference change.
      if (x !is RuntimeException && x !is OutOfMemoryError) {
        throw x
      }
      null
    } finally {
      icon?.alpha = original
    }
  }

  fun cancel() {
    pending?.removeListener()
    pending = null
    motion?.cancel()
    motion = null
    val cover = overlay ?: return
    overlay = null
    stage.removeOnAttachStateChangeListener(this)
    (cover.shape as? OutgoingFrame)?.advance(1f)
    stage.overlay.remove(cover)
  }

  override fun onViewAttachedToWindow(v: View) {}

  override fun onViewDetachedFromWindow(v: View) {
    cancel()
  }
}

private fun interface Snapshot {
  fun draw(canvas: Canvas)
}

private fun drawFrame(stage: FrameLayout, canvas: Canvas) {
  stage.draw(canvas)
  if (canvas.isHardwareAccelerated) {
    return
  }
  // Bitmap and Picture recordings omit the hardware elevation shadows. Restore them
  // only on the outgoing frame, along the two edges of the visible Me list.
  val content = stage.findViewById<View>(R.id.home_me_list) ?: return
  val bounds = Rect()
  if (!content.getLocalVisibleRect(bounds)) {
    return
  }
  stage.offsetDescendantRectToMyCoords(content, bounds)
  val ink = stage.context.colors.barShadow
  val clear = ColorUtils.setAlphaComponent(ink, 0)
  val paint = Paint()
  fun shade(from: Float, to: Float) {
    paint.shader = LinearGradient(0f, from, 0f, to, ink, clear, Shader.TileMode.CLAMP)
    canvas.drawRect(bounds.left.toFloat(), minOf(from, to), bounds.right.toFloat(), maxOf(from, to), paint)
  }
  val depth = ACTION_BAR_ELEVATION.dpf
  shade(bounds.top.toFloat(), bounds.top + 2f * depth)
  shade(bounds.bottom.toFloat(), bounds.bottom - depth)
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun recordFrame(stage: FrameLayout): Snapshot {
  // Drawing the live hierarchy straight into a RenderNode would reference the children's
  // display lists, which are discarded during remount. Picture freezes their draw commands
  // while still accepting hardware bitmaps for playback on a hardware canvas.
  val picture = Picture()
  val recording = picture.beginRecording(stage.width, stage.height)
  try {
    drawFrame(stage, recording)
  } finally {
    picture.endRecording()
  }
  val node = RenderNode("ThemeReveal")
  node.setPosition(0, 0, stage.width, stage.height)
  node.setUseCompositingLayer(true, null)
  val canvas = node.beginRecording()
  try {
    canvas.drawPicture(picture)
  } finally {
    node.endRecording()
  }
  return Snapshot { target ->
    if (target.isHardwareAccelerated) {
      target.drawRenderNode(node)
    }
  }
}

private class OutgoingFrame(
  private val image: Snapshot,
  private val x: Float,
  private val y: Float,
  stageWidth: Int,
  stageHeight: Int,
  color: Int,
  private val retract: Boolean,
  private val outgoing: DayNightDrawable?
) : Shape() {
  var incoming: DayNightDrawable? = null
  private var elapsed = 0f
  private val easing = PathInterpolator(.4f, 0f, .2f, 1f)
  private val cutout = Path()
  private val radius = hypot(max(x, stageWidth - x), max(y, stageHeight - y)) + 1f
  private val tint = ColorUtils.setAlphaComponent(color, 51)
  private val gradient = RadialGradient(
    x, y, radius, intArrayOf(tint, tint, ColorUtils.setAlphaComponent(color, 0)),
    floatArrayOf(0f, .78f, 1f), Shader.TileMode.CLAMP
  )

  fun advance(progress: Float) {
    elapsed = TOTAL_MS * progress
    val morph = (elapsed / MORPH_MS).coerceIn(0f, 1f)
    val sun = easing.getInterpolation(if (retract) 1f - morph else morph)
    outgoing?.sunFraction = sun
    incoming?.sunFraction = sun
  }

  override fun draw(canvas: Canvas, paint: Paint) {
    // The dark theme always occupies the circle. Reverse both moving edges on return.
    val time = if (retract) TOTAL_MS - elapsed else elapsed
    val outer = easing.getInterpolation((time / EXPAND_MS).coerceIn(0f, 1f))
    val inner = easing.getInterpolation(((time - LEAD_MS) / EXPAND_MS).coerceIn(0f, 1f))
    if ((!retract && 1f <= inner) || (retract && 0f >= outer)) {
      return
    }
    cutout.run {
      rewind()
      fillType = Path.FillType.EVEN_ODD
      if (!retract) {
        addRect(0f, 0f, width, height, Path.Direction.CW)
      }
      addCircle(x, y, radius * inner, Path.Direction.CW)
    }
    canvas.withSave {
      clipPath(cutout)
      image.draw(this)
      outgoing?.draw(this)
    }
    if (outer > inner) {
      val thickness = radius * (1f - inner / outer)
      paint.run {
        shader = gradient
        style = Paint.Style.STROKE
        strokeWidth = thickness
      }
      canvas.withScale(outer, outer, x, y) {
        drawCircle(x, y, radius - thickness / 2f, paint)
      }
    }
  }
}
