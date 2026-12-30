package io.github.kerynex.android.modules.profile

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.animation.PathInterpolator

// The icon keeps bouncing after the sheet has landed. Frame counts are relative to 60 Hz.
internal enum class AvatarBounce(private val frames: IntArray, private val scales: FloatArray) {
  OPEN(intArrayOf(0, 6, 23, 33, 38, 43, 47), floatArrayOf(1f, .90f, 1.06f, .90f, 1.03f, .98f, 1f)),
  CLOSE(intArrayOf(0, 7, 15, 22, 31, 36), floatArrayOf(1f, .90f, 1.06f, .92f, 1.02f, 1f));

  private val easeOut = PathInterpolator(0f, 0f, .58f, 1f)
  private val easeBoth = PathInterpolator(.42f, 0f, .58f, 1f)
  private val easeIn = PathInterpolator(.42f, 0f, 1f, 1f)
  val duration = frames.last() * 1000L / 60

  fun scale(tick: Float, initial: Float): Float {
    val frame = tick * frames.last()
    var end = 1
    while (end < frames.lastIndex && frame > frames[end]) {
      ++end
    }
    val easing = when (end) {
      1                -> easeOut
      frames.lastIndex -> easeIn
      else             -> easeBoth
    }
    val start = if (1 == end) initial else scales[end - 1]
    val t = (frame - frames[end - 1]) / (frames[end] - frames[end - 1])
    return start + (scales[end] - start) * easing.getInterpolation(t)
  }
}

internal class AvatarEditDrawable(fill: Int, ink: Int) : Drawable() {
  private val badge = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply { this.color = fill }
  private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    .apply { this.color = ink }

  private val glyph = Path()
  private val outline = PathMeasure()
  private val trace = Path()
  private var opacity = 255
  private var shape = 0f
  private var angle = 0f
  private var lift = 0f

  var iconScale = 1f
    set(value) {
      field = value
      invalidateSelf()
    }

  var progress = 0f
    set(value) {
      field = value.coerceIn(0f, 1f)
      invalidateSelf()
    }

  var morph = 0f
    set(value) {
      val next = value.coerceIn(0f, 1f)
      if (field != next) {
        field = next
        // Keep the pose a function of travel so a back press retraces the same arc.
        val tuck = smooth(.16f, .52f)
        val release = smooth(.52f, .86f)
        angle = 14f * smooth(0f, .16f) - 154f * tuck + 148f * release - 8f * smooth(.86f, 1f)
        lift = 96f * (tuck - release)
        val target = smooth(.32f, .84f)
        if (shape != target) {
          shape = target
          updateGlyph()
        }
        invalidateSelf()
      }
    }

  init {
    updateGlyph()
    // The entrance trace must stay on the pencil even if its shape changes mid-animation.
    outline.setPath(Path(glyph), false)
  }

  private fun smooth(start: Float, end: Float): Float {
    val t = ((morph - start) / (end - start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
  }

  private fun mix(from: Float, to: Float) = from + (to - from) * shape

  private fun line(x: Float, y: Float, cameraX: Float, cameraY: Float) {
    glyph.lineTo(mix(x, cameraX), mix(y, cameraY))
  }

  private fun curve(
    cx: Float, cy: Float, x: Float, y: Float,
    cameraCX: Float, cameraCY: Float, cameraX: Float, cameraY: Float
  ) {
    glyph.quadTo(mix(cx, cameraCX), mix(cy, cameraCY), mix(x, cameraX), mix(y, cameraY))
  }

  // The camera's raised housing unfolds from the pencil's straight edge (143,647) to (648,143).
  private fun shoulder(fraction: Float, x: Float, y: Float) {
    line(143f + 505f * fraction, 647f - 504f * fraction, x, y)
  }

  private fun shoulderCurve(fraction: Float, cx: Float, cy: Float, x: Float, y: Float) {
    val middle = fraction - .025f
    curve(143f + 505f * middle, 647f - 504f * middle, 143f + 505f * fraction, 647f - 504f * fraction, cx, cy, x, y)
  }

  // Material Symbols Rounded edit and photo_camera (Google, Apache 2.0), on the 960-unit grid.
  // Each pair of segments has matching winding and control points, including the aperture.
  private fun updateGlyph() {
    glyph.rewind()
    glyph.fillType = Path.FillType.EVEN_ODD
    glyph.moveTo(mix(160f, 140f), 840f)
    curve(143f, 840f, 131.5f, 828.5f, 116f, 840f, 98f, 822f)
    curve(120f, 817f, 120f, 800f, 80f, 804f, 80f, 780f)
    line(120f, 703f, 80f, 267f)
    curve(120f, 687f, 126f, 672.5f, 80f, 244f, 98f, 225.5f)
    curve(132f, 658f, 143f, 647f, 116f, 207f, 140f, 207f)
    shoulder(.2f, 287f, 207f)
    shoulder(.3f, 342f, 141f)
    shoulderCurve(.35f, 350f, 130f, 362f, 125f)
    shoulderCurve(.4f, 374f, 120f, 388f, 120f)
    shoulder(.6f, 572f, 120f)
    shoulderCurve(.65f, 586f, 120f, 598f, 125f)
    shoulderCurve(.7f, 610f, 130f, 618f, 141f)
    shoulder(.8f, 673f, 207f)
    line(648f, 143f, 820f, 207f)
    curve(660f, 132f, 674.5f, 126f, 843f, 207f, 861.5f, 225.5f)
    curve(689f, 120f, 705f, 120f, 880f, 244f, 880f, 267f)
    curve(721f, 120f, 736f, 126f, 880f, 283f, 880f, 298f)
    curve(751f, 132f, 762f, 144f, 880f, 313f, 880f, 324f)
    line(817f, 200f, 880f, 380f)
    curve(829f, 211f, 834.5f, 226f, 880f, 391f, 880f, 406f)
    curve(840f, 241f, 840f, 256f, 880f, 421f, 880f, 436f)
    curve(840f, 272f, 834.5f, 286.5f, 880f, 452f, 880f, 466.5f)
    curve(829f, 301f, 817f, 313f, 880f, 481f, 880f, 493f)
    line(313f, 817f, 880f, 780f)
    curve(302f, 828f, 287.5f, 834f, 880f, 804f, 861.5f, 822f)
    curve(273f, 840f, 257f, 840f, 843f, 840f, 820f, 840f)
    glyph.close()

    glyph.moveTo(mix(704f, 479.5f), mix(312f, 693f))
    curve(718f, 298f, 732f, 284f, 552f, 693f, 601f, 644f)
    curve(746f, 270f, 760f, 256f, 650f, 595f, 650f, 522.5f)
    curve(746f, 242f, 732f, 228f, 650f, 450f, 601f, 401.5f)
    curve(718f, 214f, 704f, 200f, 552f, 353f, 479.5f, 353f)
    curve(690f, 214f, 676f, 228f, 407f, 353f, 358.5f, 401.5f)
    curve(662f, 242f, 648f, 256f, 310f, 450f, 310f, 522.5f)
    curve(662f, 270f, 676f, 284f, 310f, 595f, 358.5f, 644f)
    curve(690f, 298f, 704f, 312f, 407f, 693f, 479.5f, 693f)
    glyph.close()
  }

  override fun draw(canvas: Canvas) {
    if (0f >= progress) {
      return
    }
    val checkpoint = canvas.save()
    val radius = minOf(bounds.width(), bounds.height()) / 2f
    canvas.translate(bounds.exactCenterX(), bounds.exactCenterY())
    badge.alpha = (opacity * (progress * 4f).coerceAtMost(1f)).toInt()
    canvas.drawCircle(0f, 0f, radius, badge)
    canvas.translate(-radius / 2f, -radius / 2f)
    canvas.scale(radius / 960f, radius / 960f)
    val fill = ((progress - .58f) / .42f).coerceIn(0f, 1f)
    if (1f > fill) {
      val length = outline.length * ((progress - .08f) / .62f).coerceIn(0f, 1f)
      trace.rewind()
      outline.getSegment(0f, length, trace, true)
      pen.run {
        style = Paint.Style.STROKE
        strokeWidth = 52f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        alpha = (opacity * (1f - fill)).toInt()
      }
      canvas.drawPath(trace, pen)
    }
    if (0f < fill) {
      pen.run {
        style = Paint.Style.FILL
        alpha = (opacity * fill).toInt()
      }
      // Only the ink moves. The touch target, circular background and ripple stay aligned.
      val fold = 4f * shape * (1f - shape)
      val squash = shape * (iconScale - 1f)
      canvas.translate(0f, -lift)
      canvas.rotate(angle, 480f, 480f)
      canvas.scale(iconScale - .36f * fold, iconScale - .46f * fold - .8f * squash, 480f, 480f)
      canvas.drawPath(glyph, pen)
      if (0f < shape) {
        val x = mix(704f, 479.5f)
        val y = mix(256f, 522.5f) + 200f * squash
        val radiusLens = 110f * shape * shape
        val rx = radiusLens * (1f + squash)
        val ry = radiusLens * (1f - squash)
        canvas.drawOval(x - rx, y - ry, x + rx, y + ry, pen)
      }
    }
    canvas.restoreToCount(checkpoint)
  }

  override fun setAlpha(alpha: Int) {
    opacity = alpha
    invalidateSelf()
  }

  override fun setColorFilter(colorFilter: ColorFilter?) {
    badge.colorFilter = colorFilter
    pen.colorFilter = colorFilter
    invalidateSelf()
  }

  @Deprecated("Deprecated in Android")
  override fun getOpacity() = PixelFormat.TRANSLUCENT
}
