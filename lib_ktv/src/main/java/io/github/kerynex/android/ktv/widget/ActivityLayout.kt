package io.github.kerynex.android.ktv.widget

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import io.github.kerynex.android.ktv.base.VirtualActivity

class ActivityLayout(context: Context, attrs: AttributeSet?, style: Int, res: Int) : FrameLayout(context, attrs, style, res) {
  constructor(context: Context, attrs: AttributeSet?, style: Int) : this(context, attrs, style, 0)
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  private data class Entry(val activity: VirtualActivity, val view: View)

  private val activities = mutableListOf<Entry>()
  private val easing = PathInterpolator(0f, 0f, 0.2f, 1f)
  private var pageMotion: ValueAnimator? = null
  private var enteringRoot = false
  private var movingRoot = false
  private var dismissing = false
  private var started = false
  private var companionPage: Entry? = null
  val routes: List<String> get() = activities.map { it.activity.route }
  val currentActivity: VirtualActivity? get() = activities.lastOrNull()?.activity

  // Return true when a custom transition takes the place of the default page motion.
  var onActivityChanged: ((VirtualActivity, Boolean) -> Boolean)? = null

  fun bind(root: VirtualActivity, restored: List<VirtualActivity>) {
    check(activities.isEmpty())
    push(root)
    restored.forEach { push(it) }
    enteringRoot = root.rootFromBottom && restored.isEmpty()
    onActivityChanged?.invoke(activities.last().activity, true)
  }

  fun replaceRoot(root: VirtualActivity, restored: List<VirtualActivity>, startNow: Boolean) {
    val previous = activities.lastOrNull()
    val outgoing = true == previous?.activity?.rootFromBottom && !root.rootFromBottom
    val retain = startNow && null != previous && previous.view.isLaidOut &&
      (outgoing || root.rootFromBottom) && ValueAnimator.areAnimatorsEnabled()
    val position = previous?.view?.translationY ?: 0f
    stop()
    companionPage = null
    // Retire the old routes immediately. Keep only their visible surface for the handoff.
    activities.asReversed().forEach { entry ->
      if (retain && entry === previous) {
        entry.view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (outgoing) {
          startViewTransition(entry.view)
          removeView(entry.view)
        }
      } else {
        removeView(entry.view)
        entry.activity.destroy()
      }
    }
    activities.clear()
    bind(root, restored)
    if (startNow) {
      start()
    }
    if (retain) {
      if (outgoing) {
        previous.view.translationY = position
        slideRoot(previous.view, false)
      }
      afterPageMotion {
        if (outgoing) {
          endViewTransition(previous.view)
        } else {
          removeView(previous.view)
        }
        previous.activity.destroy()
      }
    }
  }

  fun dismissRoot(complete: () -> Unit) {
    if (dismissing) {
      return
    }
    dismissing = true
    val view = activities.last().view
    pageMotion?.let { motion ->
      if (motion.isStarted) {
        motion.cancel()
      } else {
        motion.end()
      }
    }
    slideRoot(view, false)
    afterPageMotion(complete)
  }

  override fun onInterceptTouchEvent(event: MotionEvent) = movingRoot || super.onInterceptTouchEvent(event)

  fun start() {
    if (!started) {
      started = true
      val top = activities.last()
      top.activity.start()
      if (enteringRoot) {
        enteringRoot = false
        slideRoot(top.view, true)
      }
    }
  }

  fun stop() {
    if (started) {
      started = false
      pageMotion?.end()
      activities.last().activity
        .stop()
    }
  }

  override fun onDetachedFromWindow() {
    pageMotion?.end()
    super.onDetachedFromWindow()
  }

  fun close() {
    stop()
    dismissing = false
    companionPage = null
    activities.run {
      asReversed()
        .forEach { it.activity.destroy() }
      clear()
    }
    removeAllViews()
  }

  fun onBackPressed(): Boolean = currentActivity?.let(::pop) ?: false

  fun lastMatching(predicate: (VirtualActivity) -> Boolean) = activities.lastOrNull { predicate(it.activity) }?.activity

  // Keep a single back stack. A visible list may replace its detail without stacking old chats.
  fun arrangePanes(list: VirtualActivity?, listWidth: Int) {
    val top = activities.lastOrNull() ?: return
    val master = activities.lastOrNull { it.activity === list }
    val split = null != master && 0 < listWidth
    companionPage?.takeIf { it !== top && it !== master }?.view?.visibility = View.GONE
    companionPage = master?.takeIf { split && it !== top }
    fun position(entry: Entry, width: Int, offset: Int) {
      val view = entry.view
      val params = view.layoutParams as LayoutParams
      if (width != params.width || offset != params.marginStart) {
        params.width = width
        params.marginStart = offset
        view.layoutParams = params
      }
      view.visibility = View.VISIBLE
    }
    if (split) {
      position(master, listWidth, 0)
      if (top !== master) {
        position(top, LayoutParams.MATCH_PARENT, listWidth)
      }
    } else {
      position(top, LayoutParams.MATCH_PARENT, 0)
    }
  }

  // Ignore callbacks from a covered activity, including late results after navigation.
  internal fun present(source: VirtualActivity, activity: VirtualActivity, clicked: View?) {
    if (started && source === activities.lastOrNull()?.activity) {
      push(activity, clicked)
    } else if (started && source === companionPage?.activity) {
      pageMotion?.end()
      activities.last().activity
        .stop()
      while (activities.last().activity !== source) {
        val outgoing = activities.removeAt(activities.lastIndex)
        removeView(outgoing.view)
        outgoing.activity.destroy()
      }
      companionPage = null
      push(activity, clicked, previousStopped = true)
    }
  }

  private fun push(activity: VirtualActivity, clicked: View? = null, previousStopped: Boolean = false) {
    pageMotion?.end()
    val underlying = activities.lastOrNull()?.view
    // ViewPager can reattach a cached tab without another layout. Take its position before onStop or GONE.
    val anchor = if (started && null != underlying && (null != clicked || null != activity.origin)) {
      PageAnchor.capture(this, clicked ?: activity.origin?.invoke())
    } else {
      null
    }
    activities.lastOrNull()
      ?.let {
        if (started && !previousStopped) {
          it.activity.stop()
        }
        it.view.let { previous ->
          previous.clearFocus()
          if (null == anchor) {
            previous.visibility = View.GONE
          }
        }
      }
    val view = activity.attach(this)
    activities.add(Entry(activity, view))
    addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    if (started) {
      activity.start()
      val handled = onActivityChanged?.invoke(activity, true) ?: false
      if (!handled && canAnimatePage(activity)) {
        if (null != underlying && null != anchor) {
          activity.transition(0f, true)
          animateFromOrigin(activity, view, underlying, anchor) {
            if (underlying !== companionPage?.view) {
              underlying.visibility = View.GONE
            }
          }
        } else {
          animatePage(view)
        }
      }
      if (null != anchor && null == pageMotion && underlying !== companionPage?.view) {
        underlying?.visibility = View.GONE
      }
    }
  }

  // A host configuration update must also survive a cancelled or reversed page transition.
  fun afterPageMotion(action: () -> Unit) {
    val motion = pageMotion
    if (null == motion) {
      action()
      return
    }
    motion.addListener(object : AnimatorListenerAdapter() {
      override fun onAnimationEnd(animation: Animator) {
        animation.removeListener(this)
        action()
      }
    })
  }

  internal fun deferUntilTransitionEnds(source: VirtualActivity, action: () -> Unit): Boolean {
    val motion = pageMotion ?: return false
    if (!started || source !== currentActivity) {
      return false
    }
    motion.addListener(object : AnimatorListenerAdapter() {
      override fun onAnimationCancel(animation: Animator) {
        animation.removeListener(this)
      }

      override fun onAnimationEnd(animation: Animator) {
        if (started && source === currentActivity) {
          action()
        }
      }
    })
    return true
  }

  internal fun pop(source: VirtualActivity): Boolean {
    if (started && source === companionPage?.activity) {
      while (activities.last().activity !== source) {
        if (!pop(activities.last().activity)) {
          return false
        }
      }
    }
    if (!started || 1 >= activities.size || source !== activities.last().activity) {
      return false
    }
    // Reverse an interrupted entrance from its current opacity and position.
    pageMotion?.let { motion ->
      if (!motion.isStarted) {
        // Dispatch cancellation to deferred callbacks even before the first draw.
        motion.start()
      }
      motion.cancel()
    }
    val outgoing = activities.removeAt(activities.lastIndex)
    val view = outgoing.view
    outgoing.activity.stop()
    // Keep drawing the departing page without leaving it in the input or navigation hierarchy.
    startViewTransition(view)
    removeView(view)
    val previous = activities.last()
    previous.view.visibility = View.VISIBLE
    previous.activity.start()
    val handled = onActivityChanged?.invoke(previous.activity, false) ?: false
    fun complete() {
      endViewTransition(view)
      outgoing.activity.destroy()
    }
    if (!handled && canAnimatePage(previous.activity) && view.isLaidOut && 0f < view.alpha) {
      if (null != source.origin) {
        animateFromOrigin(source, view, previous.view, null, ::complete)
      } else {
        animatePage(view, previous.view, ::complete)
      }
    } else {
      complete()
    }
    return true
  }

  private fun animateFromOrigin(
    page: VirtualActivity,
    view: View,
    underlying: View,
    entrance: PageAnchor?,
    complete: () -> Unit
  ) {
    val opening = null != entrance
    val initial = page.progress
    // On a full return the card reaches the row in 240 ms. Keep the last 60 ms for
    // the avatar and text to come into focus. Interrupted openings reverse in place.
    val collapse = if (!opening && 1f == initial && !page.drawsOwnTransition && null == page.sharedElement) {
      PathInterpolator(0.5f, 0f, 0.14f, 1f)
    } else {
      null
    }
    val motion = ValueAnimator.ofFloat(initial, if (opening) 1f else 0f)
    pageMotion = motion
    var transform: PageTransform? = null
    val observer = viewTreeObserver
    val deadline = SystemClock.uptimeMillis() + 96L
    val prepare = object : ViewTreeObserver.OnPreDrawListener {
      override fun onPreDraw(): Boolean {
        // The previous page just resumed. Let its list commit the latest diff and lay out the new holder.
        val ready = opening || (page.originReady?.invoke() ?: true)
        if (!ready && SystemClock.uptimeMillis() < deadline) {
          postInvalidateOnAnimation()
          return true
        }
        observer.removeOnPreDrawListener(this)
        if (page.drawsOwnTransition) {
          val linear = page.linearTransitionMillis(opening)
          val duration = linear ?: if (opening) 260L else 240L
          motion.duration = if (opening) duration else (duration * initial).toLong()
          motion.interpolator = if (null == linear) {
            PathInterpolator(.24f, 0f, .18f, 1f)
          } else {
            LinearInterpolator()
          }
          motion.start()
          return true
        }
        val anchor = entrance ?: if (ready) PageAnchor.capture(this@ActivityLayout, page.origin?.invoke()) else null
        val target = page.sharedElement
        val snapshot = anchor?.snapshotFor(target, opening)
        if (null != anchor && null != snapshot) {
          transform = PageTransform(this@ActivityLayout, view, anchor, target, opening, snapshot, page.rowTransitionTint)
          val duration = if (null != target) {
            if (opening) 275L else 240L
          } else {
            if (opening) 320L else 300L
          }
          motion.duration = if (opening) duration else (duration * initial).toLong()
          motion.interpolator = if (null == collapse) PathInterpolator(0.3f, 0f, 0.2f, 1f) else LinearInterpolator()
        } else {
          // A pending photo or a row outside the viewport has no usable shared pixels.
          motion.duration = if (opening) 220L else (220L * initial).toLong()
          motion.interpolator = easing
        }
        motion.start()
        return true
      }
    }
    motion.addUpdateListener {
      val value = it.animatedValue as Float
      val active = transform
      if (page.drawsOwnTransition) {
        page.transition(value, opening)
      } else if (null != active) {
        val elapsed = 1f - value
        val progress = if (null == collapse) value else 1f - collapse.getInterpolation((elapsed / 0.8f).coerceAtMost(1f))
        active.setProgress(progress, if (null == collapse) null else elapsed)
        page.transition(progress, opening)
      } else {
        slide(view, underlying, value)
      }
    }
    motion.addListener(object : AnimatorListenerAdapter() {
      override fun onAnimationEnd(animation: Animator) {
        if (observer.isAlive) {
          observer.removeOnPreDrawListener(prepare)
        }
        if (pageMotion === animation) {
          pageMotion = null
          transform?.finish()
          underlying.alpha = 1f
          if (opening && null == transform && !page.drawsOwnTransition) {
            page.transition(1f, true)
          }
          complete()
        }
      }
    })
    observer.addOnPreDrawListener(prepare)
    postInvalidateOnAnimation()
  }

  private fun canAnimatePage(activity: VirtualActivity) = started && activity === currentActivity && isAttachedToWindow && isLaidOut && 0 < width &&
    (Build.VERSION_CODES.O > Build.VERSION.SDK_INT || ValueAnimator.areAnimatorsEnabled())

  private fun slideRoot(view: View, opening: Boolean) {
    if (!ValueAnimator.areAnimatorsEnabled() || (!opening && !view.isLaidOut)) {
      return
    }
    val initial = if (opening) 1f else (view.translationY / height.coerceAtLeast(1)).coerceIn(0f, 1f)
    val motion = ValueAnimator.ofFloat(initial, if (opening) 0f else 1f)
    pageMotion = motion
    movingRoot = true
    motion.duration = if (opening) 300L else (250L * (1f - initial)).toLong()
    motion.interpolator = if (opening) PathInterpolator(.2f, 0f, 0f, 1f) else PathInterpolator(.4f, 0f, .8f, 1f)
    motion.addUpdateListener { view.translationY = height * (it.animatedValue as Float) }
    // Cold launches can bind the root before we know the window height.
    val prepare = object : ViewTreeObserver.OnPreDrawListener {
      override fun onPreDraw(): Boolean {
        viewTreeObserver.removeOnPreDrawListener(this)
        motion.start()
        return true
      }
    }
    motion.addListener(object : AnimatorListenerAdapter() {
      override fun onAnimationEnd(animation: Animator) {
        viewTreeObserver.removeOnPreDrawListener(prepare)
        movingRoot = false
        pageMotion = null
      }
    })
    if (opening) {
      viewTreeObserver.addOnPreDrawListener(prepare)
    } else {
      motion.start()
    }
  }

  private fun animatePage(view: View, revealed: View? = null, complete: () -> Unit = {}) {
    val forward = null == revealed
    val motion = if (forward) { ValueAnimator.ofFloat(0f, 1f) } else { ValueAnimator.ofFloat(view.alpha, 0f) }
    pageMotion = motion
    motion.run {
      duration = if (forward) { 220L } else { (220L * view.alpha).toLong() }
      interpolator = easing
      addUpdateListener {
        slide(view, revealed, it.animatedValue as Float)
      }
      addListener(object : AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: Animator) {
          if (pageMotion === animation) {
            pageMotion = null
            revealed?.alpha = 1f
            complete()
          }
        }
      })
      start()
    }
  }

  private fun slide(view: View, revealed: View?, progress: Float) {
    val offset = width * if (View.LAYOUT_DIRECTION_RTL == layoutDirection) { -0.1f } else { 0.1f }
    view.run {
      alpha = progress
      translationX = offset * (1f - progress)
    }
    // Some pages have transparent roots and rely on the stack's background.
    revealed?.alpha = 1f - progress
  }
}
