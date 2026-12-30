package io.github.kerynex.android.modules.profile

import android.Manifest
import android.content.pm.PackageManager
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import io.github.kerynex.android.R
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.onHost
import io.github.kerynex.android.tree
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class AvatarCameraTest {
  @Test
  fun livePreviewFillsThePageThenReturnsToItsCell() = onHost {
    lateinit var camera: AvatarCamera
    onActivity { host ->
      assumeTrue(PackageManager.PERMISSION_GRANTED == host.checkSelfPermission(Manifest.permission.CAMERA))
      camera = AvatarCamera(host, { start -> start() }, { fail("Opening the preview must not take a photo") })
      val stage = FrameLayout(host).apply {
        this.addView(camera.slot, FrameLayout.LayoutParams(108.dpi, 218.dpi, Gravity.START or Gravity.CENTER_VERTICAL))
        this.addView(camera.root, MATCH_PARENT, MATCH_PARENT)
      }
      host.addContentView(stage, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
      camera.start()
    }
    try {
      awaitView("preview in the camera tile") {
        camera.root.isShown && camera.slot.width == camera.root.clipBounds?.width()
      }
      onActivity {
        assertTrue(camera.slot.performClick())
      }
      awaitView("full-screen preview") {
        camera.root.width == camera.root.clipBounds?.width() && camera.root.height == camera.root.clipBounds?.height()
      }
      onActivity { host ->
        val shutter = camera.root.tree().first { it.contentDescription == host.getString(R.string.avatar_capture) }
        assertTrue(shutter.isShown)
        assertTrue(camera.collapse())
      }
      awaitView("preview back in its cell") {
        !camera.root.isClickable && camera.slot.width == camera.root.clipBounds?.width()
      }
    } finally {
      onActivity { camera.stop() }
    }
  }
}
