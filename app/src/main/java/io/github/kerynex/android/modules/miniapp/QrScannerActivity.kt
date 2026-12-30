package io.github.kerynex.android.modules.miniapp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*

internal fun Context.scanNotice(unavailable: Boolean, start: () -> Unit, cancel: () -> Unit) = column().apply {
  this.gravity = Gravity.CENTER
  pad(26, 20)
  put(label(getString(R.string.qr_title), 22, bold = true).center())
  put(label(getString(R.string.qr_privacy), 15, colors.secondary), gap = 16)
  if (unavailable) {
    put(label(getString(R.string.qr_unavailable), color = colors.error), gap = 10)
  }
  put(action(getString(if (unavailable) R.string.retry else R.string.qr_start), true, start), gap = 22)
  put(action(getString(R.string.cancel), click = cancel))
}

class QrScannerActivity : AppCompatActivity() {
  companion object {
    const val RESULT_QR_DATA = "qr_data"
  }

  private var camera: ProcessCameraProvider? = null
  private var analyzer: ImageAnalysis? = null
  private var scanner: BarcodeScanner? = null
  private var active = false
  private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    if (granted) {
      scan()
    } else {
      notice(true)
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    notice(false)
  }

  private fun notice(failed: Boolean) {
    release()
    content(FrameLayout(this).apply {
      addView(context.scanNotice(failed, { permission.launch(Manifest.permission.CAMERA) }, ::finish))
    })
  }

  @androidx.annotation.OptIn(ExperimentalGetImage::class)
  private fun scan() {
    active = true
    val view = PreviewView(this)
    content(FrameLayout(this).apply {
      addView(view)
      addView(iconButton(Glyph.CLOSE, R.string.cancel) { finish() }, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.END))
    })
    val executor = ContextCompat.getMainExecutor(this)
    val provider = ProcessCameraProvider.getInstance(this)
    provider.addListener({
      if (!active || isFinishing) {
        return@addListener
      }
      try {
        val preview = Preview.Builder().build()
        preview.setSurfaceProvider(view.surfaceProvider)
        val reader = BarcodeScanning.getClient()
        scanner = reader
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        analyzer = analysis
        analysis.setAnalyzer(executor) { frame ->
          val image = frame.image
          if (null == image || !active) {
            frame.close()
            return@setAnalyzer
          }
          try {
            reader.process(InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees)).addOnCompleteListener(executor) { task ->
              frame.close()
              if (!active || isFinishing) {
                return@addOnCompleteListener
              }
              if (!task.isSuccessful) {
                notice(true)
                return@addOnCompleteListener
              }
              task.result.firstOrNull { Barcode.FORMAT_QR_CODE == it.format }?.rawValue?.let { code ->
                active = false
                setResult(RESULT_OK, Intent().putExtra(RESULT_QR_DATA, code))
                finish()
              }
            }
          } catch (x: Throwable) {
            frame.close()
            notice(true)
          }
        }
        camera = provider.get()
        camera?.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
      } catch (x: Throwable) {
        notice(true)
      }
    }, executor)
  }

  private fun release() {
    active = false
    analyzer?.clearAnalyzer()
    camera?.unbindAll()
    scanner?.close()
    scanner = null
    camera = null
    analyzer = null
  }

  override fun onDestroy() {
    release()
    super.onDestroy()
  }
}
