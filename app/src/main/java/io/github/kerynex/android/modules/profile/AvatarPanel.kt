package io.github.kerynex.android.modules.profile

import android.net.Uri
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.R
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.MotionClock
import java.io.File

internal class AvatarPanel(
  host: LauncherActivity,
  private val content: View,
  private val badge: AvatarEditDrawable,
  requestAccess: () -> Unit,
  systemPicker: () -> Unit,
  select: (Uri) -> Unit,
  requestCamera: (() -> Unit) -> Unit,
  captured: (File) -> Unit
) {
  companion object {
    const val SIZE = 32
    const val TARGET = 48
  }

  private val camera = AvatarCamera(host, requestCamera, captured)
  private val album = AvatarAlbum(host, requestAccess, systemPicker, select, camera.slot)
  private val shade = View(host).apply {
    this.setBackgroundColor(host.colors.avatarAlbumScrim)
    this.contentDescription = context.getString(R.string.cancel)
    this.setTag(R.id.localized_description, R.string.cancel)
    this.setOnClickListener { dismiss() }
  }
  private val surface = AlbumSurface(host).apply {
    this.addView(album.root, MATCH_PARENT, MATCH_PARENT)
    this.attachHeader(album.title, album::rewind)
  }
  val root = FrameLayout(host).apply {
    this.visibility = View.GONE
    this.addView(shade, MATCH_PARENT, MATCH_PARENT)
    this.addView(surface, MATCH_PARENT, MATCH_PARENT)
    this.addView(camera.root, MATCH_PARENT, MATCH_PARENT)
  }
  private var fraction = 0f
  private var closing = false
  private var closeFrom = 1f
  private var closeAt = 1f
  private var pose = 0f
  private val originalAccessibility = content.importantForAccessibility
  private val spring = OvershootInterpolator(1.22f)
  private var bounce: MotionClock.Track? = null
  private val motion = MotionClock.Track(340L, { tick ->
    pose = tick
    fraction = if (closing) closeFrom * MotionClock.ease.getInterpolation(tick / closeAt) else spring.getInterpolation(tick)
    badge.morph = tick
    render()
  }, ::settle)
  val showing get() = View.VISIBLE == root.visibility
  val ready get() = showing && !closing && !motion.active

  fun show() {
    if (showing) {
      return
    }
    closing = false
    content.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    surface.reveal(0f, false)
    shade.alpha = 0f
    root.visibility = View.VISIBLE
    album.start()
    camera.start()
    play(true)
  }

  private fun play(open: Boolean) {
    bounce?.cancel()
    val curve = if (open) AvatarBounce.OPEN else AvatarBounce.CLOSE
    val initial = badge.iconScale
    bounce = MotionClock.Track(curve.duration, { tick ->
      badge.iconScale = curve.scale(tick, initial)
    }).also { it.play() }
    motion.play(open)
  }

  private fun render() {
    shade.alpha = fraction.coerceIn(0f, 1f)
    surface.reveal(fraction, ready)
  }

  private fun settle(open: Boolean) {
    if (!open) {
      camera.stop()
      root.visibility = View.GONE
      content.importantForAccessibility = originalAccessibility
      closing = false
    }
  }

  fun back() {
    if (camera.collapse() || surface.collapse()) {
      return
    }
    dismiss()
  }

  fun dismiss(immediate: Boolean = false) {
    if (!showing) {
      return
    }
    if (!closing) {
      closeFrom = fraction
      closeAt = pose.coerceAtLeast(.001f)
      closing = true
      surface.stop()
      render()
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
      camera.start()
    }
  }

  fun stop() {
    if (motion.active) {
      motion.finish()
    }
    bounce?.finish()
    surface.stop()
    camera.stop()
    album.stop()
  }

  fun destroy() {
    motion.cancel()
    bounce?.cancel()
    surface.stop()
    camera.stop()
    album.destroy()
  }
}
