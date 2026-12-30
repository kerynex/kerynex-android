package io.github.kerynex.android.modules.settings

import android.content.Context
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.CacheKind
import io.github.kerynex.android.core.MediaCache
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal data class CacheState(
  val sizes: Map<CacheKind, Long> = emptyMap(),
  val selected: Set<CacheKind> = emptySet(),
  val busy: Boolean = false,
  val failed: Boolean = false
)

internal class CachePresenter(private val context: Context) : Presenter() {
  val state = MutableStateFlow(CacheState())

  init {
    refresh()
  }

  fun toggle(kind: CacheKind) {
    val current = state.value
    if (!current.busy && 0L < (current.sizes[kind] ?: 0L)) {
      val selected = current.selected
      state.value = current.copy(selected = if (kind in selected) selected - kind else selected + kind)
    }
  }

  fun refresh(remove: Set<CacheKind> = emptySet()) {
    if (state.value.busy) {
      return
    }
    state.value = state.value.copy(busy = true, failed = false)
    scope.launch {
      try {
        val sizes = MediaCache.summary(context, remove)
        state.value = CacheState(sizes, sizes.filterValues { 0L < it }.keys)
      } catch (x: Throwable) {
        ensureActive()
        state.value = CacheState(failed = true)
      }
    }
  }
}
