package io.github.kerynex.android.modules.intro

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.modules.theme.colors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal class IntroArtwork(context: Context, attrs: AttributeSet?, style: Int, res: Int) : View(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  // Matching clockwise cubic segments let the inner edge of the moon become the shield rim,
  // then the message tail rounds into the agent's chin. No bitmap frames are needed.
  private val outlines = arrayOf(
    floatArrayOf(
      112f, 52f,
      117f, 52f, 118f, 55f, 115f, 59f,
      108f, 68f, 105f, 78f, 105f, 88f,
      105f, 116f, 127f, 138f, 155f, 138f,
      164f, 138f, 172f, 136f, 180f, 132f,
      185f, 129f, 188f, 132f, 186f, 137f,
      182f, 152f, 171f, 166f, 157f, 175f,
      146f, 182f, 132f, 186f, 118f, 186f,
      108f, 186f, 98f, 184f, 89f, 180f,
      81f, 176f, 74f, 171f, 68f, 164f,
      57f, 152f, 50f, 136f, 50f, 118f,
      50f, 96f, 61f, 76f, 78f, 64f,
      88f, 57f, 100f, 53f, 112f, 52f
    ),
    floatArrayOf(
      120f, 48f,
      122f, 48f, 124f, 48f, 126f, 49f,
      142f, 55f, 158f, 60f, 174f, 66f,
      181f, 68f, 184f, 74f, 184f, 81f,
      184f, 102f, 183f, 117f, 178f, 132f,
      175f, 142f, 170f, 151f, 164f, 159f,
      155f, 171f, 144f, 180f, 129f, 188f,
      123f, 191f, 117f, 191f, 111f, 188f,
      102f, 183f, 94f, 178f, 88f, 172f,
      80f, 165f, 74f, 159f, 69f, 150f,
      58f, 132f, 56f, 108f, 56f, 81f,
      56f, 74f, 59f, 68f, 66f, 66f,
      84f, 60f, 114f, 48f, 120f, 48f
    ),
    floatArrayOf(
      110f, 58f,
      120f, 58f, 126f, 58f, 134f, 58f,
      148f, 58f, 159f, 62f, 168f, 71f,
      177f, 80f, 180f, 92f, 180f, 106f,
      180f, 120f, 176f, 132f, 166f, 142f,
      158f, 150f, 146f, 154f, 134f, 154f,
      126f, 154f, 120f, 154f, 112f, 154f,
      99f, 161f, 87f, 168f, 74f, 174f,
      70f, 176f, 67f, 173f, 68f, 168f,
      69f, 162f, 70f, 155f, 71f, 149f,
      53f, 141f, 46f, 127f, 46f, 106f,
      46f, 87f, 52f, 76f, 62f, 68f,
      74f, 58f, 85f, 58f, 110f, 58f
    ),
    floatArrayOf(
      120f, 70f,
      130f, 70f, 140f, 70f, 148f, 70f,
      162f, 70f, 173f, 74f, 181f, 84f,
      188f, 92f, 190f, 102f, 190f, 116f,
      190f, 122f, 190f, 130f, 190f, 136f,
      190f, 149f, 185f, 160f, 175f, 168f,
      169f, 173f, 160f, 176f, 150f, 176f,
      140f, 176f, 130f, 176f, 120f, 176f,
      110f, 176f, 100f, 176f, 90f, 176f,
      77f, 176f, 66f, 171f, 59f, 162f,
      51f, 152f, 50f, 144f, 50f, 116f,
      50f, 96f, 55f, 84f, 69f, 76f,
      79f, 70f, 88f, 70f, 120f, 70f
    )
  )
  private val points = FloatArray(outlines.first().size)
  private val path = Path()
  private val detail = Path()
  private val palette = context.colors
  private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.shader = RadialGradient(120f, 120f, 118f, palette.primaryContainer,
      ColorUtils.setAlphaComponent(palette.primaryContainer, 0), Shader.TileMode.CLAMP)
  }
  private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.shader = LinearGradient(64f, 56f, 160f, 180f, ColorUtils.blendARGB(palette.primary, palette.tertiary, .38f),
      palette.primary, Shader.TileMode.CLAMP)
  }
  private val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = palette.tertiary }
  private val sparkle = Paint(Paint.ANTI_ALIAS_FLAG)
  private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = palette.onPrimary
    this.strokeCap = Paint.Cap.ROUND
    this.strokeJoin = Paint.Join.ROUND
  }

  var position = 0f
    set(value) {
      field = value.coerceIn(0f, outlines.lastIndex.toFloat())
      invalidate()
    }

  override fun onDraw(canvas: Canvas) {
    val size = minOf(width.toFloat(), height.toFloat(), 320.dpf)
    val checkpoint = canvas.save()
    canvas.translate((width - size) / 2f, (height - size) / 2f)
    canvas.scale(size / 240f, size / 240f)
    canvas.drawCircle(120f, 120f, 118f, halo)

    val first = minOf(position.toInt(), outlines.lastIndex - 1)
    val fraction = position - first
    val t = fraction * fraction * (3f - 2f * fraction)
    val swing = sin(2 * PI * t).toFloat()
    val from = outlines[first]
    val to = outlines[first + 1]
    for (index in points.indices) {
      points[index] = from[index] + (to[index] - from[index]) * t
    }
    path.rewind()
    path.moveTo(points[0], points[1])
    for (i in 2 until points.size step 6) {
      path.cubicTo(points[i], points[i + 1], points[i + 2], points[i + 3], points[i + 4], points[i + 5])
    }
    path.close()

    val phase = first + t
    val quiet = weight(phase, IntroStep.QUIET)
    val reliable = ((weight(phase, IntroStep.RELIABLE) - .30f) / .70f).coerceAtLeast(0f)
    val connected = weight(phase, IntroStep.CONNECTED)
    val agent = weight(phase, IntroStep.AGENTS)
    star(canvas, 46f + 6f * swing, 64f, 8f)
    star(canvas, 206f, 174f - 8f * swing, 6f)
    canvas.drawCircle(54f, 184f, 4f, accent)
    canvas.drawCircle(196f, 80f, 3f, accent)
    canvas.rotate(-6f * swing, 120f, 120f)
    if (0f < connected) {
      val layer = canvas.save()
      canvas.scale(connected, connected, 126f, 114f)
      canvas.drawRoundRect(84f, 98f, 198f, 172f, 34f, 34f, accent)
      detail.rewind()
      detail.moveTo(138f, 166f)
      detail.lineTo(176f, 186f)
      detail.quadTo(182f, 189f, 181f, 182f)
      detail.lineTo(177f, 152f)
      detail.close()
      canvas.drawPath(detail, accent)
      canvas.restoreToCount(layer)
    }
    if (0f < agent) {
      val top = 78f - 34f * agent
      canvas.drawRoundRect(116f, top, 124f, 80f, 4f, 4f, accent)
      val layer = canvas.save()
      canvas.rotate(-54f * (1f - agent), 120f, top)
      sparkle.color = ColorUtils.blendARGB(palette.tertiary, palette.primary, agent)
      star(canvas, 120f, top, 18f * agent, sparkle)
      star(canvas, 120f + 16f * agent, top - 10f * agent, 6f * agent * agent)
      canvas.restoreToCount(layer)
      canvas.drawRoundRect(92f - 58f * agent, 106f, 148f + 58f * agent, 140f, 14f, 14f, accent)
    }
    canvas.drawPath(path, face)
    if (0f < quiet) {
      star(canvas, 150f, 84f, 24f * quiet)
      star(canvas, 130f, 112f, 6f * quiet)
    }
    if (0f < reliable) {
      val layer = canvas.save()
      canvas.scale(reliable, reliable, 120f, 116f)
      ink.style = Paint.Style.STROKE
      ink.strokeWidth = 14f
      detail.rewind()
      detail.moveTo(90f, 116f)
      detail.lineTo(110f, 136f)
      detail.lineTo(150f, 96f)
      canvas.drawPath(detail, ink)
      canvas.restoreToCount(layer)
    }
    // The two outside typing dots become the eyes. The middle one drops into the smile.
    val typing = ((connected + agent - .58f) / .42f).coerceIn(0f, 1f)
    if (0f < typing) {
      ink.style = Paint.Style.FILL
      val radius = 7f * typing
      val center = 112f + 8f * agent
      val spread = 26f + 2f * agent
      val y = 106f + 6f * agent
      val h = radius + 5f * agent
      canvas.drawRoundRect(center - spread - radius, y - h, center - spread + radius, y + h, radius, radius, ink)
      canvas.drawRoundRect(center + spread - radius, y - h, center + spread + radius, y + h, radius, radius, ink)
      if (0f < agent) {
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = 2f * radius - 6f * agent
        val mouth = y + 26f * agent
        detail.rewind()
        detail.moveTo(center - 14f * agent, mouth)
        detail.quadTo(center, mouth + 14f * agent, center + 14f * agent, mouth)
        canvas.drawPath(detail, ink)
      } else {
        canvas.drawCircle(center, y, radius, ink)
      }
    }
    canvas.restoreToCount(checkpoint)
  }

  private fun weight(phase: Float, page: IntroStep) = (1f - abs(phase - page.ordinal)).coerceAtLeast(0f)

  private fun star(canvas: Canvas, x: Float, y: Float, size: Float, paint: Paint = accent) {
    detail.rewind()
    detail.moveTo(x, y - size)
    detail.quadTo(x, y, x + size, y)
    detail.quadTo(x, y, x, y + size)
    detail.quadTo(x, y, x - size, y)
    detail.quadTo(x, y, x, y - size)
    canvas.drawPath(detail, paint)
  }
}
