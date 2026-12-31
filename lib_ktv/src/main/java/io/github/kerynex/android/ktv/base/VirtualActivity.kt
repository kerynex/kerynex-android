package io.github.kerynex.android.ktv.base

import android.content.Context
import android.view.View
import io.github.kerynex.android.ktv.widget.ActivityLayout

abstract class VirtualActivity {
  abstract val route: String
  var origin: (() -> View?)? = null
  var originReady: (() -> Boolean)? = null
  open val rowTransitionTint: Int? get() = null
  open val drawsOwnTransition: Boolean get() = false
  // Multi-stage transitions apply their own easing to a single reversible clock.
  open fun linearTransitionMillis(opening: Boolean): Long? = null
  open val rootFromBottom: Boolean get() = false
  var sharedElement: View? = null
    protected set
  internal var progress = 1f
    private set

  private lateinit var owner: ActivityLayout
  protected val context: Context get() = owner.context

  protected abstract fun onCreate(): View
  protected open fun onStart() {}
  protected open fun onStop() {}
  protected open fun onDestroy() {}
  protected open fun onTransitionProgress(progress: Float, opening: Boolean) {}

  internal fun transition(value: Float, opening: Boolean) {
    progress = value
    onTransitionProgress(value, opening)
  }

  protected fun presentActivity(activity: VirtualActivity, clicked: View? = null) = owner.present(this, activity, clicked)
  protected fun isCurrentPage() = owner.currentActivity === this
  protected fun deferUntilTransitionEnds(action: () -> Unit) = owner.deferUntilTransitionEnds(this, action)
  protected fun finish() = owner.pop(this)

  // A configuration change can replace the window before the animator's last frame is drawn.
  protected fun finishThen(action: () -> Unit) {
    if (finish()) {
      owner.afterPageMotion {
        if (owner.isAttachedToWindow) {
          owner.post(action)
        } else {
          action()
        }
      }
    }
  }

  internal fun attach(layout: ActivityLayout): View {
    check(!::owner.isInitialized)
    owner = layout
    return onCreate()
  }

  internal fun start() = onStart()
  internal fun stop() = onStop()
  internal fun destroy() = onDestroy()
}
