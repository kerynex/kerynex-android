package io.github.kerynex.android.modules.miniapp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal fun Context.scanNotice(
  unavailable: Boolean,
  start: () -> Unit,
  cancel: () -> Unit,
  forMiniApp: Boolean = true,
  gallery: (() -> Unit)? = null
) = column()
  .apply {
    this.gravity = Gravity.CENTER
    this.pad(26, 20)
    this.put(label(caption(R.string.qr_title), 22, bold = true)
      .center())
    if (forMiniApp) {
      this.put(label(caption(R.string.qr_privacy), 16, colors.secondary), gap = 16)
    }
    if (unavailable) {
      this.put(label(caption(R.string.qr_unavailable), color = colors.error), gap = 10)
    }
    this.put(action(getString(if (unavailable) R.string.retry else R.string.qr_start), true, start), gap = 22)
    if (null != gallery) {
      this.put(action(caption(R.string.media_gallery), click = gallery))
    }
    this.put(action(caption(R.string.cancel), click = cancel))
  }

class QrScannerActivity : AppCompatActivity() {
  companion object {
    const val RESULT_QR_DATA = "qr_data"
    const val EXTRA_FROM_HOME = "from_home"
    private const val IMAGE_TYPE = "image/*"
  }

  private val fromHome by lazy { intent.getBooleanExtra(EXTRA_FROM_HOME, false) }
  private val executor = Dispatchers.Default.limitedParallelism(1)
    .asExecutor()
  private var provider: ProcessCameraProvider? = null
  private var camera: Camera? = null
  private var preview: Preview? = null
  private var analyzer: ImageAnalysis? = null
  private var surface: PreviewView? = null
  private var light: ImageButton? = null
  private var guide: ScanGuide? = null
  private var generation = 0
  private var started = false
  private var picking = false
  private var completed = false

  private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    if (granted) {
      scan()
    } else {
      notice(true)
    }
  }

  private val gallery = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
    lifecycleScope.launch {
      val value = try {
        uri?.let { readGalleryCode(applicationContext, it) }
      } catch (x: Throwable) {
        if (x is CancellationException) {
          throw x
        }
        null
      }
      ensureActive()
      picking = false
      if (null != value) {
        complete(value)
      } else {
        if (null != uri) {
          this@QrScannerActivity.notice(getString(R.string.qr_no_code))
        }
        bind()
      }
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (fromHome) {
      requestCamera()
    } else {
      notice(false)
    }
  }

  private fun requestCamera() {
    if (PackageManager.PERMISSION_GRANTED == ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)) {
      scan()
    } else {
      permission.launch(Manifest.permission.CAMERA)
    }
  }

  private fun pick() {
    if (picking || completed) {
      return
    }
    picking = true
    release()
    try {
      gallery.launch(IMAGE_TYPE)
    } catch (x: Throwable) {
      picking = false
      notice(getString(R.string.error_unknown))
      bind()
    }
  }

  private fun notice(failed: Boolean) {
    release()
    surface = null
    light = null
    guide = null
    val message = scanNotice(failed, ::requestCamera, ::finish, !fromHome, ::pick)
    content(FrameLayout(this)
      .apply { this.addView(message) })
  }

  private fun scan() {
    if (completed || isFinishing) {
      return
    }
    release()
    val view = PreviewView(this)
    surface = view
    val screen = FrameLayout(this)
    screen.setBackgroundColor(Color.BLACK)
    screen.addView(view, -1, -1)
    val finder = ScanGuide(this)
    guide = finder
    screen.addView(finder, -1, -1)
    val close = iconButton(Glyph.CLOSE, R.string.cancel, ::finish)
    val photo = iconButton(Glyph.GALLERY, R.string.media_gallery, ::pick)
    val flash = iconButton(Glyph.LIGHT_ON, R.string.qr_light_on) {
      camera?.let { active ->
        active.cameraControl.enableTorch(TorchState.ON != active.cameraInfo.torchState.value)
      }
    }
    for (button in listOf(close, photo, flash)) {
      button.setColorFilter(Color.WHITE)
      button.background = box(0x77000000, 26)
    }
    flash.isVisible = false
    light = flash
    fun control(button: ImageButton, gravity: Int) {
      val params = FrameLayout.LayoutParams(52.dpi, 52.dpi, gravity)
      params.setMargins(16.dpi, 16.dpi, 16.dpi, 16.dpi)
      screen.addView(button, params)
    }
    control(close, Gravity.TOP or Gravity.END)
    control(photo, Gravity.BOTTOM or Gravity.END)
    control(flash, Gravity.BOTTOM or Gravity.START)
    val hint = label(caption(R.string.qr_guide), 16, Color.WHITE)
      .apply {
        this.background = box(0x99000000.toInt(), 22)
        this.pad(20, 10)
      }
    screen.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
      .apply { this.bottomMargin = 96.dpi })
    content(screen)
    bind()
  }

  private fun bind() {
    val view = surface ?: return
    if (!started || picking || completed || isFinishing || null != analyzer) {
      return
    }
    val token = ++generation
    val main = ContextCompat.getMainExecutor(this)
    val future = ProcessCameraProvider.getInstance(this)
    future.addListener({
      if (token != generation || !started || isFinishing) {
        return@addListener
      }
      try {
        val cameras = future.get()
        provider = cameras
        val feed = Preview.Builder()
          .build()
        feed.setSurfaceProvider(view.surfaceProvider)
        preview = feed
        val analysis = ImageAnalysis.Builder()
          .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
          .build()
        analyzer = analysis
        val decoder = QRDecoder()
        analysis.setAnalyzer(executor) { image ->
          val value = try {
            val plane = image.planes.first()
            decoder.read(plane.buffer, image.width, image.height, plane.rowStride, plane.pixelStride)
          } catch (x: Throwable) {
            main.execute {
              if (analysis === analyzer && !isFinishing) {
                notice(true)
              }
            }
            null
          } finally {
            image.close()
          }
          if (null != value) {
            main.execute {
              if (started && analysis === analyzer) {
                complete(value)
              }
            }
          }
        }
        val selector = if (cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
          CameraSelector.DEFAULT_BACK_CAMERA
        } else {
          CameraSelector.DEFAULT_FRONT_CAMERA
        }
        val active = cameras.bindToLifecycle(this, selector, feed, analysis)
        camera = active
        view.previewStreamState.observe(this) { status ->
          if (active === camera) {
            guide?.preview(PreviewView.StreamState.STREAMING == status)
          }
        }
        if (active.cameraInfo.hasFlashUnit()) {
          active.cameraInfo.torchState.observe(this) { state ->
            if (active === camera) {
              val lit = TorchState.ON == state
              light?.run {
                isVisible = true
                setImageDrawable(symbol(if (lit) Glyph.LIGHT_OFF else Glyph.LIGHT_ON, Color.WHITE))
                contentDescription = getString(if (lit) R.string.qr_light_off else R.string.qr_light_on)
              }
            }
          }
        }
      } catch (x: Throwable) {
        notice(true)
      }
    }, main)
  }

  private fun complete(value: String) {
    if (completed || isFinishing || isDestroyed) {
      return
    }
    completed = true
    release()
    val result = Intent()
      .putExtra(RESULT_QR_DATA, value)
    setResult(RESULT_OK, result)
    finish()
  }

  private fun release() {
    ++generation
    surface?.previewStreamState?.removeObservers(this)
    guide?.preview(false)
    camera?.cameraInfo?.torchState?.removeObservers(this)
    light?.isVisible = false
    analyzer?.clearAnalyzer()
    val bindings = listOfNotNull(preview, analyzer)
    if (bindings.isNotEmpty()) {
      provider?.unbind(*bindings.toTypedArray())
    }
    camera = null
    provider = null
    analyzer = null
    preview = null
  }

  override fun onStart() {
    super.onStart()
    started = true
    bind()
  }

  override fun onStop() {
    started = false
    release()
    super.onStop()
  }

  override fun onDestroy() {
    release()
    super.onDestroy()
  }
}
