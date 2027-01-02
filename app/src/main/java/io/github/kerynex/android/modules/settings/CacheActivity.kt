package io.github.kerynex.android.modules.settings

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.TextView
import android.view.animation.AnimationUtils
import io.github.kerynex.android.R
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.CacheKind
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

private val CacheKind.label: Int
  get() = when (this) {
    CacheKind.PHOTOS -> R.string.cache_photos
    CacheKind.VIDEOS -> R.string.cache_videos
    CacheKind.AUDIO  -> R.string.cache_audio
    CacheKind.FILES  -> R.string.cache_files
  }

internal class CacheActivity : BaseActivity(Routes.CACHE) {
  private lateinit var presenter: CachePresenter
  private lateinit var chart: CacheChart
  private var visible = false
  private val measure = Runnable {
    if (visible && isCurrentPage() && !deferUntilTransitionEnds(::refresh)) {
      refresh()
    }
  }

  private fun refresh() {
    if (visible && isCurrentPage()) {
      presenter.refresh()
    }
  }

  override fun onCreateView(): View = with(host) {
    presenter = own(CachePresenter(applicationContext, preferences))
    chart = CacheChart(host, presenter::toggle)
    val button = progressButton(R.string.cache_clear) {
      val state = presenter.state.value
      if (CachePhase.FAILED == state.phase) {
        refresh()
      } else if (state.canClear) {
        val names = state.selected.joinToString { getString(it.label) }
        confirm(R.string.cache_clear, getString(R.string.cache_warning, names)) {
          if (isCurrentPage()) {
            presenter.refresh(state.selected)
          }
        }
      }
    }
    watch(presenter.state) { state ->
      chart.render(state)
      val failed = CachePhase.FAILED == state.phase
      button.setText(if (failed) R.string.retry else R.string.cache_clear)
      button.loading = CachePhase.CLEARING == state.phase || CachePhase.MEASURING == state.phase
      button.isEnabled = failed || state.canClear
    }
    watch(presenter.cleared) { notice(getString(R.string.cache_done)) }
    column()
      .apply {
        this.put(top(caption(R.string.cache_title), ::back))
        this.grow(chart.list)
        this.put(host.column()
          .apply {
            this.pad(20, 12)
            this.put(button)
          })
      }
  }

  override fun onStart() {
    super.onStart()
    visible = true
    // The page animator is registered after onStart, including on a restored stack.
    chart.list.post(measure)
  }

  override fun onStop() {
    visible = false
    chart.list.removeCallbacks(measure)
    presenter.stopMeasuring()
    chart.finish()
    super.onStop()
  }

  override fun onDestroy() {
    chart.list.removeCallbacks(measure)
    chart.finish()
    chart.list.adapter = null
    super.onDestroy()
  }
}

internal class CacheChart(private val context: Context, private val toggle: (CacheKind) -> Unit) {
  private val colors = context.colors
  private val inks = intArrayOf(colors.primary, colors.tertiary, colors.secondary, colors.error)
  private val amounts = CacheAmounts()
  private val track = CacheBar(colors.surfaceVariant, inks, amounts)
  private val total = context.label(size = 32, bold = true)
    .center()
  private val note = context.label(size = 14, color = colors.onSurfaceVariant)
    .center()
  private val legends = CacheKind.entries.map { Legend(this, it) }
  private val motion = ValueAnimator.ofFloat(0f, 1f)
    .apply {
      this.duration = 560L
      this.interpolator = AnimationUtils.loadInterpolator(context, android.R.interpolator.fast_out_slow_in)
      this.addUpdateListener { display(it.animatedFraction) }
    }
  private var target: Map<CacheKind, Long>? = null
  val list = context.items()
    .apply {
      this.setPadding(20.dpi, 16.dpi, 20.dpi, 12.dpi)
      this.showControls(buildList {
        add(context.column()
          .apply {
            this.put(context.label(context.caption(R.string.cache_storage), 16, colors.primary)
              .center())
            this.put(total, gap = 8)
            this.put(note, gap = 4)
            this.put(View(context)
              .apply { this.background = track }, height = 16.dpi, gap = 20)
            this.setPadding(0, 0, 0, 16.dpi)
          })
        legends.forEach { add(it.row) }
        add(context.label(context.caption(R.string.cache_note), 14, colors.onSurfaceVariant)
          .apply { this.pad(0, 16) })
      })
    }

  private class Legend(chart: CacheChart, val kind: CacheKind) {
    private val owner = java.lang.ref.WeakReference(chart)
    private val context = chart.context
    private val colors = context.colors
    private val ink = chart.inks[kind.ordinal]
    val amount = context.label(size = 14, color = colors.onSurfaceVariant)
      .single()
    val check = CheckBox(context)
      .apply {
        this.isClickable = false
        this.isFocusable = false
        this.buttonTintList = ColorStateList.valueOf(colors.primary)
      }
    val row = context.row()
      .apply {
        this.minimumHeight = 56.dpi
        this.gravity = Gravity.CENTER_VERTICAL
        this.press { owner.get()?.toggle?.invoke(kind) }
        this.put(View(context)
          .apply { this.background = context.box(ink, 6) }, 12.dpi, 12.dpi)
        this.grow(context.label(context.caption(kind.label))
          .apply { this.setPaddingRelative(14.dpi, 0, 8.dpi, 0) })
        this.put(amount)
        this.put(check, gap = 6)
      }

    fun update(state: CacheState) {
      val enabled = state.ready && 0L < (state.sizes[kind] ?: 0L)
      row.isEnabled = enabled
      check.run {
        isEnabled = enabled
        isChecked = kind in state.selected
        alpha = if (enabled) 1f else 0.38f
      }
    }
  }

  fun render(state: CacheState) {
    legends.forEach { it.update(state) }
    note.setText(when (state.phase) {
      CachePhase.READY    -> if (state.sizes.values.any { 0L < it }) R.string.cache_desc else R.string.cache_empty
      CachePhase.CLEARING -> R.string.cache_clearing
      CachePhase.FAILED   -> R.string.cache_failed
      else                -> R.string.cache_measuring
    })
    if (null == target) {
      display(0f)
    }
    if (state.ready && target != state.sizes) {
      target = state.sizes
      motion.cancel()
      amounts.target(state.sizes)
      if (list.isLaidOut && list.isShown && ValueAnimator.areAnimatorsEnabled()) {
        motion.start()
      } else {
        display(1f)
      }
    }
  }

  private fun display(progress: Float) {
    amounts.advance(progress)
    total.showSize(amounts.values.sum())
    for (legend in legends) {
      legend.amount.showSize(amounts.values[legend.kind.ordinal])
    }
    track.invalidateSelf()
  }

  private fun TextView.showSize(bytes: Long) {
    val formatted = Formatter.formatShortFileSize(context, bytes)
    if (formatted != text.toString()) {
      text = formatted
    }
  }

  fun finish() {
    if (motion.isStarted) {
      motion.end()
    }
  }
}
