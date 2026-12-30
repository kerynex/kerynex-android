package io.github.kerynex.android.widgets

import io.github.kerynex.android.ktv.dpi
import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import io.github.kerynex.android.R
import io.github.kerynex.android.modules.theme.colors

internal class RecyclerListView(context: Context, attrs: AttributeSet?, style: Int) : RecyclerView(context, attrs, style) {
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, androidx.recyclerview.R.attr.recyclerViewStyle)
  constructor(context: Context) : this(context, null)

  private var empty: LinearLayout? = null
  private var translation: (() -> Unit)? = null

  fun translateEmptyState() {
    translation?.invoke()
  }
  private var headers = 0
  private var shown = false
  private var retry: (() -> Unit)? = null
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

  fun emptyState(icon: Int, title: Int, detail: Int = 0, headerCount: Int = 0, action: (() -> Unit)? = null) {
    translation = { emptyState(icon, title, detail, headerCount, action) }
    empty?.let { overlay.remove(it) }
    if (shown) {
      contentDescription = null
      setOnClickListener(null)
      isClickable = false
    }
    shown = false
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
          this.put(context.label(context.getString(detail), 14, context.colors.onSurfaceVariant)
            .center(), gap = 6)
        }
        this.contentDescription = listOf(title, detail)
          .filter { 0 != it }
          .joinToString(" ") { context.getString(it) }
      }
    refresh()
  }

  private fun refresh() {
    val message = empty ?: return
    val show = (adapter?.itemCount ?: 0) <= headers
    if (show != shown) {
      shown = show
      if (show) {
        overlay.add(message)
        contentDescription = message.contentDescription
        if (null != retry) {
          setOnClickListener { retry?.invoke() }
        }
      } else {
        overlay.remove(message)
        contentDescription = null
        setOnClickListener(null)
        isClickable = false
      }
    }
    if (show) {
      positionMessage()
    }
  }

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    super.onLayout(changed, l, t, r, b)
    positionMessage()
  }

  private fun positionMessage() {
    val message = empty ?: return
    if (!shown || 0 >= width) {
      return
    }
    val start = if (0 < headers) getChildAt(childCount - 1)?.bottom ?: 0 else paddingTop
    val space = (height - start - paddingBottom).coerceAtLeast(0)
    message.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(space, MeasureSpec.AT_MOST))
    val top = start + (space - message.measuredHeight) / 2
    message.layout(0, top, width, top + message.measuredHeight)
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
