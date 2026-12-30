package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.ktv.dpi
import android.text.format.Formatter
import android.view.View
import android.widget.CheckBox
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.CacheKind
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal class CacheActivity : BaseActivity(Routes.CACHE) {
  override fun onCreateView(): View = with(host) {
    val presenter = own(CachePresenter(applicationContext))
    val names = mapOf(
      CacheKind.PHOTOS to R.string.cache_photos,
      CacheKind.VIDEOS to R.string.cache_videos,
      CacheKind.AUDIO to R.string.cache_audio,
      CacheKind.FILES to R.string.cache_files
    )
    val inks = listOf(colors.primary, colors.tertiary, colors.secondary, colors.error)
    val total = label(size = 32, bold = true)
      .center()
    val bar = row()
      .apply { this.background = box(colors.surfaceVariant, 8) }
    val list = items()
    list.emptyState(R.drawable.ic_ms_description, R.string.cache_empty)
    val button = progressButton(R.string.cache_clear) {
      val state = presenter.state.value
      if (state.failed) {
        presenter.refresh()
      } else {
        val text = state.selected.joinToString { getString(names.getValue(it)) }
        confirm(R.string.cache_clear, getString(R.string.cache_warning, text)) {
          presenter.refresh(state.selected)
        }
      }
    }
    watch(presenter.state) { state ->
      val size = state.sizes.values.sum()
      total.text = when {
        state.failed                   -> getString(R.string.cache_failed)
        state.busy && 0L == size       -> getString(R.string.cache_measuring)
        else                           -> Formatter.formatFileSize(host, size)
      }
      bar.removeAllViews()
      button.loading = state.busy
      button.isEnabled = state.failed || state.selected.isNotEmpty()
      button.setText(if (state.failed) R.string.retry else R.string.cache_clear)
      list.visibility = if (state.busy && 0L == size || state.failed) View.INVISIBLE else View.VISIBLE
      list.showRows(state.sizes.filterValues { 0 < it }
        .map { (kind, bytes) ->
          val color = inks[kind.ordinal]
          bar.put(View(host)
            .apply { this.setBackgroundColor(color) }, 0, 12.dpi, bytes.toFloat() / size)
          ListRow(kind.name, state) {
            val check = CheckBox(host)
              .apply {
                this.isChecked = kind in state.selected
                this.isClickable = false
                this.isFocusable = false
              }
            val dot = View(host)
              .apply {
                this.minimumWidth = 14.dpi
                this.minimumHeight = 14.dpi
                this.background = box(color, 8)
              }
            entry(getString(names.getValue(kind)), Formatter.formatFileSize(host, bytes), dot, check) { presenter.toggle(kind) }
          }
        })
    }
    column()
      .apply {
        this.put(top(caption(R.string.cache_title), ::back))
        this.grow(column()
          .apply {
            this.pad(20, 16)
            this.put(total)
            this.put(label(caption(R.string.cache_desc), 14, colors.onSurfaceVariant)
              .center(), gap = 8)
            this.put(bar, height = 12.dpi, gap = 22)
            this.grow(list)
            this.put(button, gap = 16)
          })
      }
  }
}
