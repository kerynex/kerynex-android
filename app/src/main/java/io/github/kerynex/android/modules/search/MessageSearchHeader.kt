package io.github.kerynex.android.modules.search

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.TextView
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal const val SEARCH_INSET = 12
internal const val SEARCH_HEIGHT = 44
internal const val SEARCH_TOP = 8
private const val TITLE_HEIGHT = 56

// The idle label and the editor must share their baseline and leading edge, including in RTL.
internal fun TextView.styleSearchText() {
  gravity = Gravity.START or Gravity.CENTER_VERTICAL
  includeFontPadding = false
  minHeight = 0
  typeface = Typeface.DEFAULT
  compoundDrawablePadding = 14.dpi
  setCompoundDrawablesRelativeWithIntrinsicBounds(context.symbol(Glyph.SEARCH, context.colors.onSurfaceVariant), null, null, null)
  setPaddingRelative(14.dpi, 0, 0, 0)
}

internal class MessageSearchHeader(
  context: Context,
  private val moveContent: (Float) -> Unit = {}
) {
  private val title = context.label(context.caption(R.string.app_name), 22, context.colors.primary)
    .single()
    .apply {
      this.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      this.gravity = Gravity.START or Gravity.CENTER_VERTICAL
      this.setPaddingRelative(12.dpi, 0, 0, 0)
    }
  val pill = context.label(context.caption(R.string.search_placeholder), 16, context.colors.onSurfaceVariant)
    .single()
    .apply { this.styleSearchText() }
  val root = context.column()
    .apply {
      this.setPadding(SEARCH_INSET.dpi, 0, SEARCH_INSET.dpi, 8.dpi)
      this.put(title, height = TITLE_HEIGHT.dpi)
      this.put(pill, height = SEARCH_HEIGHT.dpi)
    }

  val travel: Float get() = (TITLE_HEIGHT.dpi - SEARCH_TOP.dpi).toFloat()

  fun setTitle(key: Int) {
    val caption = title.context.caption(key)
    title.run {
      setTag(R.id.localized_text, caption)
      text = caption
    }
  }

  fun setExpansion(progress: Float) {
    val fade = (progress / .68f).coerceIn(0f, 1f)
    title.run {
      pivotX = if (View.LAYOUT_DIRECTION_RTL == layoutDirection) width - paddingStart.toFloat() else paddingStart.toFloat()
      translationY = -20.dpf * fade
      scaleX = 1f - .36f * fade
      scaleY = scaleX
      alpha = 1f - fade
    }
    pill.alpha = if (0f == progress) 1f else 0f
    moveContent(progress)
  }
}
