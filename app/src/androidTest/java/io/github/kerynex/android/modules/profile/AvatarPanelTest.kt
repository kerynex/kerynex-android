package io.github.kerynex.android.modules.profile

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.ImageButton
import io.github.kerynex.android.awaitView
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.onHost
import io.github.kerynex.android.widgets.pad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

class AvatarPanelTest {
  @Test
  fun avatarCameraAndAlbumLandTogetherAndRestoreThePencil() = onHost {
    lateinit var panel: AvatarPanel
    lateinit var pencil: ImageButton
    lateinit var stage: FrameLayout
    val drawable = AvatarEditDrawable(Color.BLUE, Color.WHITE)
      .apply { this.progress = 1f }
    onActivity { host ->
      stage = FrameLayout(host)
      val content = FrameLayout(host)
      pencil = ImageButton(host)
        .apply {
          pad(0, 0)
          setImageDrawable(drawable)
        }
      content.addView(pencil, FrameLayout.LayoutParams(AvatarPanel.SIZE.dpi, AvatarPanel.SIZE.dpi, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
      stage.addView(content, MATCH_PARENT, MATCH_PARENT)
      panel = AvatarPanel(host, content, pencil, drawable, {}, {}, {}, {})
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
    onActivity {
      val root = panel.root
      val album = root.getChildAt(1)
      val camera = root.getChildAt(2) as ImageButton
      assertEquals(48.dpi, camera.width)
      assertEquals(48.dpi, camera.height)
      assertEquals(1f, camera.scaleX, 0f)
      assertEquals(1f, camera.scaleY, 0f)
      assertEquals(1f, drawable.morph, 0f)
      assertEquals(24.dpi.toFloat(), root.width - camera.x - camera.width, 0.5f)
      assertEquals(16.dpi.toFloat(), album.y - camera.y - camera.height, 0.5f)
      assertEquals(root.height * 2 / 3, root.height - album.top)
      assertSame(drawable, camera.drawable)
      panel.dismiss()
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
