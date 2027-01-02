package io.github.kerynex.android.modules.search

import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.modules.theme.isNightMode
import io.github.kerynex.android.widgets.ACTION_BAR_ELEVATION
import io.github.kerynex.android.widgets.Actionbar
import io.github.kerynex.android.widgets.grow
import io.github.kerynex.android.widgets.put
import kotlin.math.roundToInt

internal class HomeSearchLayout(
  private val editor: EditText,
  private val close: ImageButton,
  private val results: View
) {
  private val palette = editor.context.colors
  // Composite the tint onto an opaque surface so the underlying title cannot show through.
  private val revealSurface = ColorUtils.compositeColors(palette.searchReveal, palette.searchSurface)
  private val icon = SearchCloseDrawable(palette.onSurface)
  private val bar = Actionbar(editor.context)
    .apply {
      this.content(editor)
      this.action(close)
    }
  private val clip = Rect()
  private var coverage = 1f
  private var fullyOpened = true
  private var accent = -1f

  val root: LinearLayout = object : LinearLayout(editor.context) {
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
      // Keep the X available during the reveal. Invisible results must never handle a tap.
      if (1f > coverage && (event.y >= bar.bottom || event.x < close.left || event.x >= close.right)) {
        return true
      }
      return super.onInterceptTouchEvent(event)
    }
  }
    .apply {
      this.orientation = LinearLayout.VERTICAL
      this.setBackgroundColor(palette.transparent)
      this.isClickable = true
      this.put(bar)
      this.grow(results)
    }

  init {
    close.setImageDrawable(icon)
    results.run {
      setBackgroundColor(palette.background)
      addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateClip() }
    }
    // Restored routes and disabled system animations have no transition callbacks.
    setProgress(1f)
  }

  fun setProgress(progress: Float, opening: Boolean = true) {
    if (opening) {
      fullyOpened = 1f == progress
    }
    // A partial entrance must retrace its current frame. A full exit keeps its original timing.
    val barEnd = if (!opening && fullyOpened) CLOSE_BAR_END else openBarEnd
    val reveal = easing.getInterpolation((progress / barEnd).coerceIn(0f, 1f))
    val wasComplete = 1f == coverage
    coverage = easing.getInterpolation(((progress - barEnd) / (1f - barEnd)).coerceIn(0f, 1f))
    if (icon.progress != reveal) {
      icon.progress = reveal
      bar.revealFrom(close, reveal)
    }
    // Let the circle reach both corners in the accent color. The color settles while
    // the results start to open, without extending the time before keyboard focus.
    val settle = ((progress * OPEN_MILLIS - BAR_MILLIS) / COLOR_RETURN_MILLIS).coerceIn(0f, 1f)
    val amount = if (fullyOpened) 0f else 1f - easing.getInterpolation(settle)
    applyAccent(amount)
    if (wasComplete && 1f > coverage) {
      root.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
      results.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    } else if (!wasComplete && 1f == coverage) {
      root.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
      results.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }
    updateClip()
  }

  private fun applyAccent(amount: Float) {
    if (accent == amount) {
      return
    }
    accent = amount
    bar.setBackgroundColor(if (editor.context.isNightMode) palette.elevatedSurface
      else ColorUtils.blendARGB(palette.searchSurface, revealSurface, amount))
    val ink = ColorUtils.blendARGB(palette.onSurfaceVariant, palette.onSurface, amount)
    editor.setHintTextColor(ink)
  }

  private fun updateClip() {
    if (1f <= coverage) {
      results.clipBounds = null
      bar.elevation = ACTION_BAR_ELEVATION.dpf
      return
    }
    // The original bar casts the shadow until the new background covers it.
    val edge = (results.height * coverage).roundToInt()
    clip.set(0, 0, results.width, edge)
    results.clipBounds = clip
    bar.elevation = minOf(ACTION_BAR_ELEVATION.dpf, edge.toFloat())
  }

  companion object {
    private const val BAR_MILLIS = 180L
    private const val WIPE_MILLIS = 440L
    private const val COLOR_RETURN_MILLIS = 100L
    const val OPEN_MILLIS = BAR_MILLIS + WIPE_MILLIS
    const val CLOSE_MILLIS = 320L
    private const val CLOSE_BAR_END = .45f
    private val openBarEnd = BAR_MILLIS.toFloat() / OPEN_MILLIS
    private val easing = PathInterpolator(.36f, 0f, .22f, 1f)
  }
}
