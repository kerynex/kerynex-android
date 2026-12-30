package io.github.kerynex.android.modules.chat.recording

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.box
import io.github.kerynex.android.widgets.caption
import io.github.kerynex.android.widgets.press
import io.github.kerynex.android.ktv.dpi

internal class RecordingCamera(private val context: Context) {
  private val colors = context.colors
  private val circle = VideoCircle(context)
  private var active: RoundVideoRecorder? = null
  private val swap = control(R.drawable.ic_ms_flip_camera_android, R.string.rec_switch) {
    active?.switchCamera()
  }
  private val light = control(R.drawable.ic_ms_flashlight_on, R.string.rec_flash) {
    active?.torch()
  }
  private val controls = LinearLayout(context)
    .apply {
      this.background = context.box(colors.surface, 24)
      val size = 48.dpi
      this.addView(swap, size, size)
      this.addView(light, size, size)
    }
  val root = FrameLayout(context)
    .apply {
      this.isVisible = false
      this.isClickable = true
      this.setBackgroundColor(ColorUtils.setAlphaComponent(colors.background, 220))
      val margin = 8.dpi
      val circleParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER)
      circleParams.setMargins(margin, margin, margin, margin)
      this.addView(circle, circleParams)
      val note = TextView(context)
        .apply {
          this.textSize = 12f
          this.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
          val caption = context.caption(R.string.rec_full_frame)
          this.setTag(R.id.localized_text, caption)
          this.text = caption
          this.setTextColor(colors.onSurface)
          this.gravity = Gravity.CENTER
          this.setPadding(12.dpi, 6.dpi, 12.dpi, 6.dpi)
          this.background = context.box(colors.surface, 16)
        }
      val noteParams = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
      noteParams.setMargins(margin, margin, margin, 0)
      this.addView(note, noteParams)
      val controlParams = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
      controlParams.marginStart = margin
      controlParams.bottomMargin = margin
      this.addView(controls, controlParams)
    }

  private fun control(icon: Int, description: Int, action: () -> Unit) = AppCompatImageButton(context)
    .apply {
      this.setImageResource(icon)
      this.setTag(R.id.localized_description, description)
      this.contentDescription = context.getString(description)
      this.setColorFilter(colors.onSurface)
      this.press(radius = 24) {
        action()
        ready()
      }
    }

  fun show(recorder: RoundVideoRecorder) {
    active = recorder
    controls.isVisible = false
    circle.let {
      it.progress = 0f
      it.addView(recorder.preview, MATCH_PARENT, MATCH_PARENT)
    }
    root.isVisible = true
  }

  fun ready() {
    val recorder = active ?: return
    swap.isVisible = recorder.canSwitch
    light.let {
      it.isVisible = recorder.hasTorch
      it.isSelected = recorder.torchOn
      it.setColorFilter(if (it.isSelected) { colors.primary } else { colors.onSurface })
    }
    controls.isVisible = swap.isVisible || light.isVisible
  }

  fun progress(elapsed: Long) {
    circle.progress = elapsed.toFloat() / RecordPolicy.VIDEO_LIMIT_MS
    if (active?.torchOn != light.isSelected) {
      ready()
    }
  }

  fun hide() {
    active = null
    root.isVisible = false
    circle.removeAllViews()
  }
}
