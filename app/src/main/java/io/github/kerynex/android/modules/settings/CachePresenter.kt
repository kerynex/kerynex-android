package io.github.kerynex.android.modules.settings

import android.content.Context
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppPreferences
import io.github.kerynex.android.core.CacheKind
import io.github.kerynex.android.core.MediaCache
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

internal enum class CachePhase { WAITING, MEASURING, CLEARING, READY, FAILED }

internal data class CacheState(
  val sizes: Map<CacheKind, Long> = emptyMap(),
  val selected: Set<CacheKind> = emptySet(),
  val phase: CachePhase = CachePhase.WAITING
) {
  val ready get() = CachePhase.READY == phase
  val canClear get() = ready && selected.isNotEmpty()

  fun toggle(kind: CacheKind): CacheState {
    if (!ready || 0L >= (sizes[kind] ?: 0L)) {
      return this
    }
    return copy(selected = if (kind in selected) selected - kind else selected + kind)
  }

  companion object {
    fun measured(values: Map<CacheKind, Long>): CacheState {
      val available = values.filterValues { 0L < it }.keys
      return CacheState(values, available, CachePhase.READY)
    }
  }
}

internal class CachePresenter(private val context: Context, private val preferences: AppPreferences) : Presenter() {
  private val current = MutableStateFlow(CacheState())
  val state = current.asStateFlow()
  private val completed = Channel<Unit>(Channel.BUFFERED)
  val cleared = completed.receiveAsFlow()
  private var scan: Job? = null

  fun toggle(kind: CacheKind) {
    current.value = current.value.toggle(kind)
  }

  fun refresh(remove: Set<CacheKind> = emptySet()) {
    val before = current.value
    val clearing = remove.isNotEmpty()
    if (CachePhase.MEASURING == before.phase || CachePhase.CLEARING == before.phase) {
      return
    }
    if (clearing && (!before.canClear || remove != before.selected)) {
      return
    }
    current.value = before.copy(phase = if (clearing) CachePhase.CLEARING else CachePhase.MEASURING)
    scan = scope.launch {
      // The native pass returns the retained totals after deleting the selected files.
      val sizes = try {
        MediaCache.summary(context, remove)
      } catch (x: Throwable) {
        ensureActive()
        current.value = before.copy(phase = CachePhase.FAILED)
        return@launch
      }
      ensureActive()
      current.value = CacheState.measured(sizes)
      if (clearing) {
        completed.send(Unit)
      }
      try {
        preferences.rememberCacheSize(sizes.values.sum())
      } catch (x: Throwable) {
        // A failed summary write must never offer to repeat a successful deletion.
        ensureActive()
      }
    }
  }

  fun stopMeasuring() {
    if (CachePhase.MEASURING == current.value.phase) {
      scan?.cancel()
      current.value = current.value.copy(phase = CachePhase.WAITING)
    }
  }
}
