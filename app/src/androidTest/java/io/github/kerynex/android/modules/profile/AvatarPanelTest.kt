package io.github.kerynex.android.modules.profile

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.ImageButton
import io.github.kerynex.android.R
import io.github.kerynex.android.tree
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.onHost
import io.github.kerynex.android.widgets.RecyclerListView
import io.github.kerynex.android.widgets.pad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarPanelTest {
  @Test
  fun badgeStaysOnAvatarWhileCameraAppearsInsideAlbum() = onHost {
    lateinit var panel: AvatarPanel
    lateinit var pencil: ImageButton
    lateinit var stage: FrameLayout
    var offset = 0
    val drawable = AvatarEditDrawable(Color.BLUE, Color.WHITE)
      .apply { this.progress = 1f }
    onActivity { host ->
      stage = FrameLayout(host)
      val content = FrameLayout(host)
      pencil = ImageButton(host)
        .apply {
          this.pad(8, 8)
          this.setImageDrawable(drawable)
        }
      content.addView(pencil, FrameLayout.LayoutParams(AvatarPanel.TARGET.dpi, AvatarPanel.TARGET.dpi, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
      stage.addView(content, MATCH_PARENT, MATCH_PARENT)
      panel = AvatarPanel(host, content, drawable, {}, {}, {}, {}, {})
      stage.addView(panel.root, MATCH_PARENT, MATCH_PARENT)
      host.addContentView(stage, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }
    awaitView("pencil") { pencil.isLaidOut }
    onActivity {
      assertEquals(48.dpi, pencil.width)
      assertEquals(48.dpi, pencil.height)
      panel.show()
    }
    awaitView("album settled") { panel.ready && panel.root.isLaidOut }
    onActivity { host ->
      val root = panel.root
      val album = root.getChildAt(1) as AlbumSurface
      val options = album.tree()
        .first { it.contentDescription == host.getString(R.string.avatar_album_options) }
      assertEquals(4.dpf, (options.parent as View).elevation, 0f)
      assertEquals(0f, options.elevation, 0f)
      val camera = root.tree().first { view -> view.contentDescription == host.getString(R.string.media_camera) }
      assertTrue(camera.isShown)
      assertTrue(camera.width < camera.height)
      assertEquals(48.dpi, pencil.width)
      assertEquals(32.dpi.toFloat(), (pencil.width - pencil.paddingLeft - pencil.paddingRight).toFloat(), 1f)
      assertEquals(1f, drawable.morph, 0f)
      assertEquals(View.VISIBLE, pencil.visibility)
      assertEquals(0f, pencil.translationX, 0f)
      assertEquals(0f, pencil.translationY, 0f)
      assertTrue(0f < album.y && album.y < root.height)
      assertSame(drawable, pencil.drawable)
      val grid = album.tree().filterIsInstance<RecyclerListView>().first()
      offset = album.y.toInt()
      val consumed = IntArray(2)
      assertTrue(album.onStartNestedScroll(grid, grid, View.SCROLL_AXIS_VERTICAL))
      album.onNestedPreScroll(grid, 0, offset / 2, consumed)
      assertEquals(offset / 2, consumed[1])
      assertEquals((offset - offset / 2).toFloat(), album.y, 0f)
      album.onNestedPreScroll(grid, 0, offset, consumed)
      assertEquals(offset - offset / 2, consumed[1])
      assertEquals(0f, album.y, 0f)
      album.onNestedPreScroll(grid, 0, 40, consumed)
      assertEquals(0, consumed[1])
      album.onStopNestedScroll(grid)
      assertEquals(1f, drawable.morph, 0f)
      panel.back()
    }
    awaitView("album collapsed") { panel.root.getChildAt(1).y == offset.toFloat() }
    onActivity {
      assertEquals(1f, drawable.morph, 0f)
      panel.back()
    }
    awaitView("pencil restored") { !panel.showing }
    onActivity {
      assertSame(drawable, pencil.drawable)
      assertEquals(0f, drawable.morph, 0f)
      assertEquals(View.VISIBLE, pencil.visibility)
      panel.show()
      panel.dismiss()
    }
    awaitView("interrupted entrance") { !panel.showing }
    onActivity {
      assertFalse(panel.ready)
      assertEquals(0f, drawable.morph, 0f)
      panel.show()
      panel.dismiss(immediate = true)
      assertFalse(panel.showing)
      assertEquals(1f, drawable.iconScale, 0f)
      assertSame(drawable, pencil.drawable)
      panel.destroy()
    }
  }
}
