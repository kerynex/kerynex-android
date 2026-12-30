package io.github.kerynex.android.modules.profile

import android.content.Context
import android.net.Uri
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.ImageButton
import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.MotionClock
import io.github.kerynex.android.widgets.box
import io.github.kerynex.android.widgets.press

// Extend the bottom corners below the window so only the two top corners are rounded.
private class AlbumSurface(context: Context, attrs: AttributeSet?, style: Int, res: Int) : FrameLayout(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  init {
    background = context.box(context.colors.surface, 28)
    clipToOutline = true
    isClickable = true
    setPadding(0, 0, 0, 28.dpi)
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val available = (MeasureSpec.getSize(heightMeasureSpec) - paddingBottom).coerceAtLeast(0)
    val height = minOf(available * 2 / 3, (available - AvatarPanel.SIZE.dpi - AvatarPanel.GAP.dpi).coerceAtLeast(0))
    super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height + paddingBottom, MeasureSpec.EXACTLY))
  }
}

internal class AvatarPanel(
  host: LauncherActivity,
  private val content: View,
  private val edit: ImageButton,
  private val badge: AvatarEditDrawable,
  requestAccess: () -> Unit,
  systemPicker: () -> Unit,
  select: (Uri) -> Unit,
  camera: () -> Unit
) {
  companion object {
    const val SIZE = 48
    const val GAP = 16
  }

  private val album = AvatarAlbum(host, requestAccess, systemPicker, select)
  private val shade = View(host)
    .apply {
      setBackgroundColor(0x75000000)
      this.contentDescription = context.getString(R.string.cancel)
      setTag(R.id.localized_description, R.string.cancel)
      setOnClickListener { dismiss() }
    }
  private val surface = AlbumSurface(host)
    .apply {
      this.elevation = 6.dpf
      addView(album.root, MATCH_PARENT, MATCH_PARENT)
    }
  private val shutter = ImageButton(host)
    .apply {
      this.contentDescription = host.getString(R.string.media_camera)
      setTag(R.id.localized_description, R.string.media_camera)
      press(radius = SIZE / 2, action = camera)
      this.foreground = background
      this.background = null
      setPadding(0, 0, 0, 0)
    }
  val root = FrameLayout(host)
    .apply {
      this.visibility = View.GONE
      addView(shade, MATCH_PARENT, MATCH_PARENT)
      addView(surface, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.BOTTOM)
        .apply { this.bottomMargin = -28.dpi })
      addView(shutter, FrameLayout.LayoutParams(SIZE.dpi, SIZE.dpi, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
    }
  private val anchor = IntArray(2)
  private val origin = IntArray(2)
  private var fraction = 0f
  private var closing = false
  private val originalAccessibility = content.importantForAccessibility
  private var bounce: MotionClock.Track? = null
  private val motion = MotionClock.Track(340L, { tick ->
    fraction = MotionClock.ease.getInterpolation(tick)
    badge.morph = tick
    render()
  }, ::settle)
  val showing get() = View.VISIBLE == root.visibility
  val ready get() = showing && !closing && !motion.active

  init {
    root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
      if (showing) {
        render()
      }
    }
  }

  fun show() {
    if (showing) {
      return
    }
    closing = false
    content.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    edit.visibility = View.INVISIBLE
    edit.setImageDrawable(null)
    shutter.setImageDrawable(badge)
    shutter.isEnabled = false
    root.visibility = View.VISIBLE
    album.start()
    play(true)
  }

  private fun play(open: Boolean) {
    // The same drawable can change hosts while its last rebound is still running.
    bounce?.cancel()
    if (!open && 0f == badge.morph) {
      badge.iconScale = 1f
      motion.play(false)
      return
    }
    val curve = if (open) AvatarBounce.OPEN else AvatarBounce.CLOSE
    val initial = badge.iconScale
    bounce = MotionClock.Track(curve.duration, { tick ->
      badge.iconScale = curve.scale(tick, initial)
    }).also { it.play() }
    motion.play(open)
  }

  private fun render() {
    if (0 >= root.height || 0 >= shutter.width) {
      return
    }
    // Window coordinates include scrolling, insets and the offset of a split detail pane.
    edit.getLocationInWindow(anchor)
    root.getLocationInWindow(origin)
    val startX = anchor[0] - origin[0] + edit.width / 2f
    val startY = anchor[1] - origin[1] + edit.height / 2f
    val endX = root.width - 24.dpi - shutter.width / 2f
    val endY = surface.top - GAP.dpi - shutter.height / 2f
    shutter.run {
      translationX = startX + (endX - startX) * fraction - left - width / 2f
      translationY = startY + (endY - startY) * fraction - top - height / 2f
    }
    shade.alpha = fraction
    surface.translationY = (root.height - surface.top) * (1f - fraction)
  }

  private fun settle(open: Boolean) {
    shutter.isEnabled = open
    if (!open) {
      root.visibility = View.GONE
      shutter.setImageDrawable(null)
      edit.setImageDrawable(badge)
      edit.visibility = View.VISIBLE
      content.importantForAccessibility = originalAccessibility
      closing = false
    }
  }

  fun dismiss(immediate: Boolean = false) {
    if (!showing) {
      return
    }
    if (!closing) {
      closing = true
      shutter.isEnabled = false
      album.stop()
      play(false)
    }
    if (immediate) {
      if (motion.active) {
        motion.finish()
      }
      bounce?.finish()
    }
  }

  fun refresh() {
    if (showing && !closing) {
      album.start()
    }
  }

  fun stop() {
    if (motion.active) {
      motion.finish()
    }
    bounce?.finish()
    album.stop()
  }

  fun destroy() {
    motion.cancel()
    bounce?.cancel()
    album.destroy()
  }
}
