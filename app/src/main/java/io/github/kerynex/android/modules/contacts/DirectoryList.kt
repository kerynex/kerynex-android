package io.github.kerynex.android.modules.contacts

import android.content.Context
import androidx.core.view.isVisible
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import io.github.kerynex.android.R
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal class DirectoryList(
  context: Context,
  private val icon: Int,
  private val title: Int,
  private val detail: Int = 0,
  private val failure: Int = R.string.request_error,
  loadingBackground: Boolean = false,
  private val retry: () -> Unit
) {
  val rows = RowsAdapter()
  val list = context.items()
    .apply { this.adapter = rows }
  private val refresh = SwipeRefreshLayout(context)
    .apply {
      this.setColorSchemeColors(context.colors.primary)
      this.setOnRefreshListener { retry() }
      this.addView(list)
    }
  private val warning = context.row()
    .apply {
      this.setBackgroundColor(context.colors.errorContainer)
      this.pad(16, 0)
      this.grow(context.label(context.caption(failure), 14, context.colors.onErrorContainer))
      this.put(context.action(context.caption(R.string.retry), click = retry))
      this.isVisible = false
    }
  val root = context.column()
    .apply {
      this.put(warning)
      this.grow(if (loadingBackground) list.withLoadingBackground(refresh) else refresh)
    }

  init {
    list.showLoading(true)
  }

  fun status(phase: DirectoryPhase, empty: Boolean, noMatch: Boolean = false) {
    val loading = DirectoryPhase.LOADING == phase
    val failed = DirectoryPhase.FAILED == phase
    if (!loading || empty) {
      refresh.isRefreshing = false
    }
    // Keep cached rows and scroll anchors in the adapter while a refresh is failing.
    warning.isVisible = failed && !empty
    if (empty && (!loading || noMatch)) {
      when {
        failed  -> list.emptyState(icon, failure, R.string.retry, action = retry)
        noMatch -> list.emptyState(icon, R.string.group_chats_no_match, R.string.group_chats_no_match_desc)
        else    -> list.emptyState(icon, title, detail)
      }
    }
    list.showLoading(empty && loading && !noMatch)
  }

  fun close() {
    refresh.setOnRefreshListener(null)
    list.showLoading(false)
    list.adapter = null
    rows.submitList(null)
  }
}
