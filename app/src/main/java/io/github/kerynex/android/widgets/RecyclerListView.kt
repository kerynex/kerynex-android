package io.github.kerynex.android.widgets

import io.github.kerynex.android.ktv.dpi
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import io.github.kerynex.android.R
import io.github.kerynex.android.modules.theme.colors

internal fun Context.loadingIndicator(description: Int = R.string.loading) = ProgressBar(this)
  .apply {
    this.isIndeterminate = true
    this.indeterminateTintList = ColorStateList.valueOf(context.colors.primary)
    this.contentDescription = context.getString(description)
    this.setTag(R.id.localized_description, description)
  }

internal class RecyclerListView(context: Context, attrs: AttributeSet?, style: Int) : RecyclerView(context, attrs, style) {
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, androidx.recyclerview.R.attr.recyclerViewStyle)
  constructor(context: Context) : this(context, null)

  private var empty: LinearLayout? = null
  private var translation: (() -> Unit)? = null
  private var headers = 0
  private var shown: View? = null
  private var loading = false
  private val indicator by lazy(LazyThreadSafetyMode.NONE) { context.loadingIndicator() }
  private var loadingBackground: ProgressBar? = null
  private var requestedInset = 0
  private var appliedInset = 0
  private var retry: (() -> Unit)? = null
  // A ViewGroupOverlay only draws. RecyclerView handles scrolling itself and does not dispatch a View click.
  private val taps by lazy(LazyThreadSafetyMode.NONE) {
    GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
      private var target: View? = null

      override fun onDown(event: MotionEvent): Boolean {
        target = shown?.takeIf { null == findChildViewUnder(event.x, event.y) }
        return null != target
      }

      override fun onSingleTapUp(event: MotionEvent): Boolean {
        return null != target && target === shown && performClick()
      }
    })
      .apply { this.setOnDoubleTapListener(null) }
  }
  private val observer = object : AdapterDataObserver() {
    override fun onChanged() = refresh()
    override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = refresh()
    override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = refresh()
  }

  override fun setAdapter(adapter: Adapter<*>?) {
    getAdapter()
      ?.unregisterAdapterDataObserver(observer)
    super.setAdapter(adapter)
    adapter?.registerAdapterDataObserver(observer)
    refresh()
  }

  // Keep the list as the direct swipe target. The frame centers the spinner independently of list padding.
  fun withLoadingBackground(refresh: SwipeRefreshLayout): FrameLayout {
    val progress = indicator
    loadingBackground = progress
    progress.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    progress.isVisible = false
    return FrameLayout(context)
      .apply {
        this.addView(progress, FrameLayout.LayoutParams(48.dpi, 48.dpi, Gravity.CENTER))
        this.addView(refresh)
      }
  }

  fun showLoading(show: Boolean, headerCount: Int = headers) {
    if (loading != show || headers != headerCount) {
      headers = headerCount
      loading = show
      if (show) {
        indicator.contentDescription = context.getString(R.string.loading)
      }
      refresh()
    }
  }

  fun translateEmptyState() {
    if (loading) {
      indicator.contentDescription = context.getString(R.string.loading)
      if (indicator === shown) {
        contentDescription = indicator.contentDescription
      }
    }
    translation?.invoke()
  }

  fun emptyState(icon: Int, title: Int, detail: Int = 0, headerCount: Int = 0, action: (() -> Unit)? = null) {
    translation = { emptyState(icon, title, detail, headerCount, action) }
    headers = headerCount
    retry = action
    empty = context.column()
      .apply {
        this.gravity = Gravity.CENTER
        this.pad(24, 8)
        this.put(ImageView(context)
          .apply {
            this.setImageResource(icon)
            this.setColorFilter(context.colors.primary)
          }, 54.dpi, 54.dpi)
        this.put(context.label(context.getString(title), 16, bold = true)
          .center(), gap = 14)
        if (0 != detail) {
          val color = if (R.string.retry == detail) context.colors.primary else context.colors.onSurfaceVariant
          this.put(context.label(context.getString(detail), 14, color, bold = R.string.retry == detail)
            .center(), gap = 6)
        }
        this.contentDescription = listOf(title, detail)
          .filter { 0 != it }
          .joinToString(" ") { context.getString(it) }
      }
    refresh()
  }

  // The IME extends the scroll range only after the adapter has committed real rows.
  fun setKeyboardInset(bottom: Int) {
    if (requestedInset != bottom) {
      requestedInset = bottom
      updateScrollRange()
    }
  }

  private fun updateScrollRange() {
    val inset = if (0 < requestedInset && (adapter?.itemCount ?: 0) > headers) requestedInset else 0
    if (inset != appliedInset) {
      setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom - appliedInset + inset)
      appliedInset = inset
    }
  }

  private fun refresh() {
    updateScrollRange()
    // Consult committed rows here as well as on state changes. Async diffs may finish a frame later.
    val next = when {
      (adapter?.itemCount ?: 0) > headers -> null
      loading                             -> indicator
      else                                -> empty
    }
    if (next !== shown) {
      shown?.takeUnless { it === loadingBackground }
        ?.let { overlay.remove(it) }
      loadingBackground?.isVisible = next === loadingBackground
      shown = next
      contentDescription = next?.contentDescription
      setOnClickListener(null)
      isClickable = false
      if (null != next && next !== loadingBackground) {
        overlay.add(next)
        if (next === empty && null != retry) {
          setOnClickListener { retry?.invoke() }
        }
      }
    }
    positionMessage()
  }

  override fun onTouchEvent(event: MotionEvent): Boolean {
    val handled = super.onTouchEvent(event)
    if (isEnabled && isClickable && null != retry && shown === empty) {
      return taps.onTouchEvent(event) || handled
    }
    return handled
  }

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    super.onLayout(changed, l, t, r, b)
    positionMessage()
  }

  private fun positionMessage() {
    val message = shown ?: return
    if (message === loadingBackground || 0 >= width) {
      return
    }
    val start = if (0 < headers) getChildAt(childCount - 1)?.bottom ?: 0 else paddingTop
    val space = (height - start - paddingBottom).coerceAtLeast(0)
    if (message is ProgressBar) {
      val size = minOf(48.dpi, width, space)
      val spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
      message.measure(spec, spec)
    } else {
      message.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(space, MeasureSpec.AT_MOST))
    }
    val left = (width - message.measuredWidth) / 2
    val top = start + (space - message.measuredHeight) / 2
    message.layout(left, top, left + message.measuredWidth, top + message.measuredHeight)
  }

  override fun onScrollStateChanged(state: Int) {
    super.onScrollStateChanged(state)
    if (SCROLL_STATE_IDLE != state) {
      CardClock.stop(this)
    }
  }

  override fun onDetachedFromWindow() {
    CardClock.stop(this)
    super.onDetachedFromWindow()
  }
}

// One timeline drives all visible cells in reading order, regardless of the size of the data set.
internal object CardClock {
  private var active: RecyclerListView? = null
  private var clock: MotionClock.Track? = null

  fun stop(list: RecyclerListView) {
    if (list === active) {
      clock?.finish()
    }
  }

  fun play(list: RecyclerListView) {
    clock?.finish()
    val cells = list.children.sortedBy { list.getChildAdapterPosition(it) }
      .toList()
    if (cells.isEmpty() || !list.isShown || !ValueAnimator.areAnimatorsEnabled()) {
      return
    }
    active = list
    val length = 160L + (cells.size - 1) * 10L
    val motion = MotionClock.Track(length, { progress ->
      val time = (progress * length).toInt()
      cells.forEachIndexed { index, view ->
        val t = (time - index * 10).coerceIn(0, 160)
        val fraction = (1f - t / 96f).coerceAtLeast(0f)
        val size = if (96 >= t) 1.2f * (1f - fraction * fraction) else 1f + 0.2f * (160 - t) / 64f
        view.scaleX = size
        view.scaleY = size
      }
    }) {
      cells.forEach {
        it.scaleX = 1f
        it.scaleY = 1f
      }
      active = null
      clock = null
    }
    clock = motion
    motion.play()
  }
}
