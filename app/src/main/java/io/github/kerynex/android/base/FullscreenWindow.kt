package io.github.kerynex.android.base

import android.view.Window
import android.widget.FrameLayout
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updateLayoutParams
import io.github.kerynex.android.ktv.widget.ActivityLayout

internal class FullscreenWindow(window: Window, private val pages: ActivityLayout) {
  private data class Bars(val visible: Int, val behavior: Int, val lightStatus: Boolean, val lightNavigation: Boolean)

  private val controller by lazy { WindowCompat.getInsetsController(window, pages) }
  private val types = Type.statusBars() or Type.navigationBars()
  private var saved: Bars? = null
  private var returning = 0
  private var lastInsets = Insets.NONE
  private var expanded: BaseActivity? = null
  private var clipToPadding = true

  fun contentInsets(insets: WindowInsetsCompat): Insets {
    // Showing the bars is asynchronous. Keep the original thumbnail in place until they return.
    if (0 != returning && !insets.isVisible(returning)) {
      return lastInsets
    }
    returning = 0
    lastInsets = insets.getInsets(Type.systemBars() or Type.displayCutout())
    return lastInsets
  }

  fun select(page: BaseActivity?, opening: Boolean, started: Boolean) {
    if (null == page || !page.fullscreen) {
      restore()
      if (opening) {
        resetClip()
      }
      return
    }
    if (null == expanded) {
      clipToPadding = pages.clipToPadding
    }
    expanded = page
    // Only expand the preview. Changing the whole stack's padding would also relayout the chat.
    pages.clipToPadding = false
    pages.getChildAt(pages.childCount - 1)
      .updateLayoutParams<FrameLayout.LayoutParams> {
        setMargins(-pages.paddingLeft, -pages.paddingTop, -pages.paddingRight, -pages.paddingBottom)
      }
    if (started) {
      resume()
    }
  }

  fun resume() {
    if (null == expanded || expanded !== pages.currentActivity) {
      return
    }
    if (null == saved) {
      val insets = ViewCompat.getRootWindowInsets(pages)
      var visible = returning
      for (type in intArrayOf(Type.statusBars(), Type.navigationBars())) {
        if (null == insets || insets.isVisible(type)) {
          visible = visible or type
        }
      }
      saved = Bars(visible, controller.systemBarsBehavior, controller.isAppearanceLightStatusBars, controller.isAppearanceLightNavigationBars)
      returning = 0
    }
    controller.run {
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      isAppearanceLightStatusBars = false
      isAppearanceLightNavigationBars = false
      hide(types or Type.ime())
    }
  }

  fun restore() {
    val previous = saved ?: return
    saved = null
    returning = previous.visible
    controller.run {
      systemBarsBehavior = previous.behavior
      isAppearanceLightStatusBars = previous.lightStatus
      isAppearanceLightNavigationBars = previous.lightNavigation
      if (0 != previous.visible) {
        show(previous.visible)
      }
    }
  }

  fun release(page: BaseActivity) {
    if (expanded === page) {
      restore()
      // The disappearing page stays in the stack's drawing pass until its return motion ends.
      resetClip()
    }
  }

  private fun resetClip() {
    if (null != expanded) {
      pages.clipToPadding = clipToPadding
      expanded = null
    }
  }
}
