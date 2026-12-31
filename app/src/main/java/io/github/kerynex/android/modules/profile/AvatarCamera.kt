package io.github.kerynex.android.modules.profile

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

// The preview floats over a scrolling cell. Only a full-screen camera owns touch input.
private class CameraLayer(context: Context, attrs: AttributeSet?, style: Int, res: Int) : FrameLayout(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  override fun dispatchTouchEvent(event: MotionEvent) = isClickable && super.dispatchTouchEvent(event)
}

internal class AvatarCamera(
  private val host: LauncherActivity,
  private val requestCamera: (() -> Unit) -> Unit,
  private val captured: (File) -> Unit
) {
  private val main = ContextCompat.getMainExecutor(host)
  private var provider: ProcessCameraProvider? = null
  private var preview: Preview? = null
  private var capture: ImageCapture? = null
  private var active = false
  private var generation = 0
  private var front = false
  private var taking = false
  private var expanded = false
  private var suspended = false
  private var fraction = 0f
  private val bounds = Rect()
  private val visible = Rect()
  private val origin = IntArray(2)
  private val point = IntArray(2)
  private val curve = PathInterpolator(.22f, 0f, .18f, 1f)

  val slot = ImageView(host).apply {
    this.contentDescription = context.getString(R.string.media_camera)
    this.setTag(R.id.localized_description, R.string.media_camera)
    this.scaleType = ImageView.ScaleType.CENTER
    this.setImageDrawable(host.symbol(Glyph.CAMERA, host.colors.white))
    this.press(host.colors.avatarCameraTile, 0) { expand() }
  }
  private val feed = PreviewView(host).apply {
    this.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    this.scaleType = PreviewView.ScaleType.FILL_CENTER
    this.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
  }
  private val corner = ImageView(host).apply {
    this.setImageDrawable(host.symbol(Glyph.CAMERA, host.colors.white))
  }
  private val flip = host.iconButton(Glyph.SWITCH_CAMERA, R.string.rec_switch, ::switchCamera).apply {
    this.setColorFilter(host.colors.white)
  }
  private fun switchCamera() {
    if (!taking && !motion.active) {
      bind(!front)
    }
  }

  private val shutter = View(host).apply {
    this.contentDescription = host.getString(R.string.avatar_capture)
    this.setTag(R.id.localized_description, R.string.avatar_capture)
    this.press(radius = 38) { takePhoto() }
    this.foreground = background
    this.background = host.box(host.colors.avatarShutter, 38)
      .apply { this.setStroke(4.dpi, host.colors.white) }
  }
  private val controls = FrameLayout(host).apply {
    this.isVisible = false
    val center = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
    this.addView(shutter, FrameLayout.LayoutParams(76.dpi, 76.dpi, center).apply { this.bottomMargin = 44.dpi })
    this.addView(flip, FrameLayout.LayoutParams(52.dpi, 52.dpi, Gravity.BOTTOM or Gravity.END).apply {
      this.marginEnd = 46.dpi
      this.bottomMargin = 56.dpi
    })
    this.addView(host.label(host.caption(R.string.avatar_shutter_hint), 14, host.colors.white)
      .apply { this.setShadowLayer(4.dpf, 0f, 0f, host.colors.black) }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, center)
      .apply { this.bottomMargin = 10.dpi })
    val params = FrameLayout.LayoutParams(48.dpi, 48.dpi, Gravity.TOP or Gravity.START)
      .apply { this.topMargin = 8.dpi }
    this.addView(host.backButton(params) { collapse() }
      .apply { this.setColorFilter(host.colors.white) })
  }
  val root: FrameLayout = CameraLayer(host).apply {
    this.visibility = View.INVISIBLE
    this.setBackgroundColor(host.colors.black)
    this.addView(feed, MATCH_PARENT, MATCH_PARENT)
    this.addView(corner, 26.dpi, 26.dpi)
    this.addView(controls, MATCH_PARENT, MATCH_PARENT)
  }
  private val follow = ViewTreeObserver.OnPreDrawListener {
    position()
    true
  }
  private val motion = MotionClock.Track(300L, { tick ->
    fraction = curve.getInterpolation(tick)
    position()
  }, { full ->
    root.isClickable = full
    controls.isVisible = full
  })

  fun start() {
    if (!active) {
      active = true
      root.viewTreeObserver.addOnPreDrawListener(follow)
    }
    if (PackageManager.PERMISSION_GRANTED == host.checkSelfPermission(Manifest.permission.CAMERA)) {
      connect()
    }
  }

  private fun expand() {
    if (!active || motion.active || expanded) {
      return
    }
    requestCamera {
      if (active && slot.isShown) {
        expanded = true
        root.isClickable = true
        controls.isVisible = true
        motion.play()
        connect()
      }
    }
  }

  private fun connect() {
    if (null != capture) {
      return
    }
    val token = ++generation
    val future = try {
      ProcessCameraProvider.getInstance(host)
    } catch (x: Throwable) {
      unavailable()
      return
    }
    future.addListener({
      if (!active || token != generation) {
        return@addListener
      }
      try {
        val cameras = future.get()
        provider = cameras
        val rear = cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
        val selfie = cameras.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        check(rear || selfie)
        flip.isVisible = rear && selfie
        bind(!rear || front && selfie)
      } catch (x: Throwable) {
        unavailable()
      }
    }, main)
  }

  @SuppressLint("MissingPermission")
  private fun bind(selfie: Boolean) {
    val cameras = provider ?: return
    unbind()
    val rotation = root.display?.rotation ?: Surface.ROTATION_0
    val stream = Preview.Builder().setTargetRotation(rotation).build()
    val photo = ImageCapture.Builder().setTargetRotation(rotation)
      .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    val lens = if (selfie) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
    try {
      stream.setSurfaceProvider(feed.surfaceProvider)
      cameras.bindToLifecycle(host, lens, stream, photo)
      front = selfie
      preview = stream
      capture = photo
      root.visibility = View.VISIBLE
      position()
    } catch (x: Throwable) {
      cameras.unbind(stream, photo)
      unavailable()
    }
  }

  private fun unavailable() {
    root.visibility = View.INVISIBLE
    if (expanded) {
      collapse()
      host.notice(host.getString(R.string.qr_unavailable))
    }
  }

  private fun takePhoto() {
    val camera = capture ?: return
    if (motion.active || taking || !expanded) {
      return
    }
    val file = File(host.cacheDir, "avatar-${UUID.randomUUID()}.jpg")
    taking = true
    shutter.alpha = .5f
    camera.targetRotation = root.display?.rotation ?: Surface.ROTATION_0
    camera.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), main, object : ImageCapture.OnImageSavedCallback {
      override fun onImageSaved(output: ImageCapture.OutputFileResults) {
        if (active && expanded && camera === capture) {
          taken()
          captured(file)
        } else {
          discard(file)
        }
      }

      override fun onError(exception: ImageCaptureException) {
        discard(file)
        if (camera === capture) {
          taken()
          host.notice(host.getString(R.string.avatar_save_error))
        }
      }
    })
  }

  private fun taken() {
    taking = false
    shutter.alpha = 1f
  }

  private fun discard(file: File) {
    kotlinx.coroutines.Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext) { file.delete() }
  }

  // Keep a single TextureView and lens alive throughout the zoom. Only its viewport changes.
  private fun position() {
    if (!active || 0 >= root.width || 0 >= root.height) {
      return
    }
    if (!slot.isAttachedToWindow || !slot.getLocalVisibleRect(visible)) {
      if (!expanded) {
        root.alpha = 0f
        if (!slot.isAttachedToWindow && null != capture) {
          unbind()
          suspended = true
        }
      }
      return
    }
    if (suspended) {
      suspended = false
      connect()
    }
    if (null == capture) {
      return
    }
    root.alpha = 1f
    slot.getLocationInWindow(point)
    root.getLocationInWindow(origin)
    val x = point[0] - origin[0]
    val y = point[1] - origin[1]
    val remain = 1f - fraction
    bounds.set(
      ((x + visible.left) * remain).roundToInt(),
      ((y + visible.top) * remain).roundToInt(),
      (root.width + (x + visible.right - root.width) * remain).roundToInt(),
      (root.height + (y + visible.bottom - root.height) * remain).roundToInt()
    )
    root.clipBounds = bounds
    val scale = maxOf(slot.width.toFloat() / root.width, slot.height.toFloat() / root.height)
    feed.run {
      scaleX = scale + (1f - scale) * fraction
      scaleY = scaleX
      translationX = (x + (slot.width - width) / 2f) * remain
      translationY = (y + (slot.height - height) / 2f) * remain
    }
    corner.run {
      alpha = (1f - fraction * 4f).coerceIn(0f, 1f)
      translationX = (x + slot.width - width - 8.dpi).toFloat()
      translationY = (y + 10.dpi).toFloat()
    }
    controls.alpha = fraction
  }

  fun collapse(): Boolean {
    if (!expanded) {
      return motion.active
    }
    if (!taking) {
      expanded = false
      motion.play(false)
    }
    return true
  }

  private fun unbind() {
    val stream = preview
    val image = capture
    if (null != stream && null != image) {
      provider?.unbind(stream, image)
    }
    preview = null
    capture = null
  }

  fun stop() {
    active = false
    suspended = false
    ++generation
    if (root.viewTreeObserver.isAlive) {
      root.viewTreeObserver.removeOnPreDrawListener(follow)
    }
    expanded = false
    motion.play(false)
    motion.finish()
    taken()
    unbind()
    provider = null
    root.visibility = View.INVISIBLE
  }
}
