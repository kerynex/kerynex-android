package io.github.kerynex.android.widgets

import android.content.Context
import android.graphics.Paint
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.PathShape
import android.widget.ImageButton
import androidx.core.graphics.PathParser
import io.github.kerynex.android.modules.theme.colors

internal enum class Glyph(val path: String) {
  BACK("M20 12H4M11 5L4 12L11 19"),
  SEARCH("M17 10.5A6.5 6.5 0 1 1 4 10.5A6.5 6.5 0 0 1 17 10.5M15 15L21 21"),
  CHATS("M21 11A9 8 0 1 0 6 17L4 21L11 19A9 8 0 0 0 21 11ZM8 10H16M8 13H13"),
  CONTACTS("M14 8A4 4 0 1 1 6 8A4 4 0 0 1 14 8ZM2 20Q2 14 10 14T18 20M17 5Q22 8 17 11M19 15Q22 16 22 20"),
  DISCOVER("M22 12A10 10 0 1 1 2 12A10 10 0 1 1 22 12ZM16 8L14 14L8 16L10 10Z"),
  ME("M16 8A4 4 0 1 1 8 8A4 4 0 1 1 16 8ZM4 21Q4 14 12 14T20 21Z"),
  ADD("M12 4V20M4 12H20"),
  EMOJI("M22 12A10 10 0 1 1 2 12A10 10 0 1 1 22 12ZM8 9V10M16 9V10M8 14Q12 19 16 14"),
  KEYBOARD("M3 5H21V19H3ZM7 9H7.2M12 9H12.2M17 9H17.2M7 12H7.2M12 12H12.2M17 12H17.2M8 15H16"),
  MIC("M9 6A3 3 0 0 1 15 6V12A3 3 0 0 1 9 12ZM5 11A7 7 0 0 0 19 11M12 18V22"),
  SEND("M3 3L22 12L3 21L6 12ZM6 12H21"),
  CLOSE("M5 5L19 19M19 5L5 19"),
  DOWN("M12 3V20M5 13L12 20L19 13"),
  EYE("M2 12Q12 -2 22 12Q12 26 2 12ZM15 12A3 3 0 1 1 9 12A3 3 0 1 1 15 12Z"),
  GROUP("M5 7H19M5 12H19M5 17H19")
}

internal fun Context.symbol(icon: Glyph, ink: Int = colors.onSurface) =
  ShapeDrawable(PathShape(PathParser.createPathFromPathData(icon.path), 24f, 24f)).apply {
    this.intrinsicWidth = dp(24)
    this.intrinsicHeight = dp(24)
    paint.apply {
      this.isAntiAlias = true
      this.style = Paint.Style.STROKE
      this.strokeWidth = 1.8f
      this.strokeJoin = Paint.Join.ROUND
      this.strokeCap = Paint.Cap.ROUND
      this.color = ink
    }
  }

internal fun Context.iconButton(icon: Glyph, description: Int, action: () -> Unit) = ImageButton(this).apply {
  this.minimumWidth = dp(46)
  this.minimumHeight = dp(46)
  this.contentDescription = getString(description)
  setImageDrawable(symbol(icon))
  press(radius = 24, action = action)
  pad(10, 10)
}
