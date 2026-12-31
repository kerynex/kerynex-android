package io.github.kerynex.android

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.core.view.WindowInsetsControllerCompat
import io.github.kerynex.android.ktv.base.VirtualActivity
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.chat.MediaViewer
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFullscreenTest {
  private class Gallery : VirtualActivity() {
    override val route = "gallery"
    val media = MediaViewer { presentActivity(it) }
    lateinit var viewport: FrameLayout
    lateinit var thumbnail: View

    override fun onCreate(): View {
      thumbnail = ImageView(context)
        .apply {
          // Simulate incorrect message metadata, with a portrait image in a landscape slot.
          this.scaleType = ImageView.ScaleType.FIT_CENTER
          this.setBackgroundColor(Color.WHITE)
          this.setImageBitmap(Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888)
            .apply { this.eraseColor(Color.BLUE) })
        }
      viewport = FrameLayout(context)
        .apply {
          this.addView(thumbnail, FrameLayout.LayoutParams(120.dpi, 80.dpi, Gravity.CENTER))
        }
      return FrameLayout(context)
        .apply {
          this.addView(viewport, FrameLayout.LayoutParams(160.dpi, 160.dpi, Gravity.CENTER))
        }
    }
  }

  private fun View.position() = IntArray(2)
    .also { getLocationInWindow(it) }

  private fun LauncherActivity.barVisibility(): Int {
    val insets = ViewCompat.getRootWindowInsets(stack) ?: return -1
    var visible = 0
    for (type in intArrayOf(Type.statusBars(), Type.navigationBars())) {
      if (insets.isVisible(type)) {
        visible = visible or type
      }
    }
    return visible
  }

  @Test
  fun chatPreviewsOnlyShareFullyVisibleThumbnailsOnEntryAndReturn() = onHost {
    val gallery = Gallery()
    onActivity { it.stack.replaceRoot(gallery, emptyList(), true) }
    awaitView("chat viewport") { gallery.thumbnail.isLaidOut }
    onActivity {
      val viewport = gallery.viewport
      val thumbnail = gallery.thumbnail
      lateinit var page: VirtualActivity
      val media = MediaViewer(viewport) { page = it }
      for (video in listOf(false, true)) {
        for (top in listOf(true, false)) {
          viewport.clipChildren = true
          val edge = if (top) -thumbnail.top else viewport.height - thumbnail.bottom
          thumbnail.translationY = edge.toFloat()
          media.show(thumbnail, video) { awaitCancellation() }
          assertSame(thumbnail, page.origin?.invoke())

          thumbnail.translationY += if (top) -1f else 1f
          assertNull(page.origin?.invoke())
          // Even when overflow is drawn, it is outside the chat's usable area.
          viewport.clipChildren = false
          media.show(thumbnail, video) { awaitCancellation() }
          thumbnail.translationY = 0f
          assertNull(page.origin)
        }
        media.show(thumbnail, video) { awaitCancellation() }
        thumbnail.tag = Any()
        assertNull(page.origin?.invoke())
      }
    }
  }

  @Test
  fun previewsCoverTheWindowAndReturnToTheSameThumbnailWhileAudioKeepsTheBars() = onHost {
    val gallery = Gallery()
    onActivity { host ->
      host.stack.run {
        close()
        bind(gallery, emptyList())
        start()
      }
    }
    awaitView("gallery") { gallery.thumbnail.isLaidOut && 0 <= barVisibility() }
    var originalBars = 0
    var behavior = 0
    var lightStatus = false
    var lightNavigation = false
    lateinit var position: IntArray
    onActivity { host ->
      position = gallery.thumbnail.position()
      originalBars = host.barVisibility()
      WindowCompat.getInsetsController(host.window, host.stack)
        .run {
          behavior = systemBarsBehavior
          lightStatus = isAppearanceLightStatusBars
          lightNavigation = isAppearanceLightNavigationBars
        }
    }
    for (video in listOf(false, true)) {
      // Exercise the real route before a local file resolves, without a network or decoder dependency.
      onActivity { gallery.media.show(gallery.thumbnail, video) { awaitCancellation() } }
      awaitView("immersive preview") {
        stack.currentActivity !== gallery && front.isLaidOut && 1f == front.alpha && !gallery.thumbnail.isShown &&
          (Build.VERSION_CODES.R > Build.VERSION.SDK_INT || 0 == barVisibility())
      }
      onActivity { host ->
        assertEquals(host.stack.width, host.front.width)
        assertEquals(host.stack.height, host.front.height)
        assertArrayEquals(host.stack.position(), host.front.position())
        assertFalse(host.stack.clipToPadding)
        if (!video && ValueAnimator.areAnimatorsEnabled()) {
          val preview = host.stack.currentActivity?.sharedElement as ImageView
          val photo = (preview.drawable as BitmapDrawable).bitmap
          assertEquals(photo.height * 9f / 16f, photo.width.toFloat(), 1f)
          assertEquals(Color.BLUE, photo.getPixel(1, photo.height / 2))
        }
        val controller = WindowCompat.getInsetsController(host.window, host.stack)
        assertEquals(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE, controller.systemBarsBehavior)
        assertFalse(controller.isAppearanceLightStatusBars)
        assertFalse(controller.isAppearanceLightNavigationBars)
        assertTrue(host.stack.onBackPressed())
      }
      awaitView("gallery return") {
        stack.currentActivity === gallery && stack.clipToPadding && 1f == gallery.thumbnail.alpha && originalBars == barVisibility()
      }
      onActivity { host ->
        assertArrayEquals(position, gallery.thumbnail.position())
        val controller = WindowCompat.getInsetsController(host.window, host.stack)
        assertEquals(behavior, controller.systemBarsBehavior)
        assertEquals(lightStatus, controller.isAppearanceLightStatusBars)
        assertEquals(lightNavigation, controller.isAppearanceLightNavigationBars)
      }
    }
    onActivity { gallery.media.play { awaitCancellation() } }
    awaitView("audio preview") { stack.currentActivity !== gallery && front.isLaidOut && 1f == front.alpha }
    onActivity { host ->
      val stack = host.stack
      assertTrue(stack.clipToPadding)
      assertEquals(originalBars, host.barVisibility())
      assertEquals(stack.height - stack.paddingTop - stack.paddingBottom, host.front.height)
    }
  }
}
