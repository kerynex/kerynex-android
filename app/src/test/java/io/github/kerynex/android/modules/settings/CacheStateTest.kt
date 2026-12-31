package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.core.CacheKind
import org.junit.Assert.*
import org.junit.Test

class CacheStateTest {
  private val sizes = mapOf(CacheKind.PHOTOS to 160L, CacheKind.VIDEOS to 40L, CacheKind.AUDIO to 0L)

  @Test
  fun onlyAvailableAndSelectedFilesCanBeCleared() {
    val state = CacheState.measured(sizes)
    assertEquals(setOf(CacheKind.PHOTOS, CacheKind.VIDEOS), state.selected)
    assertSame(state, state.toggle(CacheKind.AUDIO))
    assertSame(state, state.toggle(CacheKind.FILES))
    val selected = state.toggle(CacheKind.PHOTOS)
    assertEquals(setOf(CacheKind.VIDEOS), selected.selected)
    assertFalse(selected.toggle(CacheKind.VIDEOS).canClear)
    for (phase in listOf(CachePhase.CLEARING, CachePhase.MEASURING, CachePhase.FAILED)) {
      val busy = selected.copy(phase = phase)
      assertFalse(busy.canClear)
      assertSame(busy, busy.toggle(CacheKind.PHOTOS))
    }
    assertFalse(CacheState.measured(emptyMap()).canClear)
  }

  @Test
  fun clearingMidAnimationContinuesFromTheDisplayedSizesAndReachesZero() {
    val amounts = CacheAmounts()
    amounts.target(sizes)
    amounts.advance(0.5f)
    assertEquals(100L, amounts.values.sum())
    val before = amounts.values.copyOf()
    amounts.target(mapOf(CacheKind.VIDEOS to 40L))
    amounts.advance(0f)
    assertArrayEquals(before, amounts.values)
    amounts.advance(1f)
    assertEquals(40L, amounts.values.sum())
    assertEquals(40L, amounts.values[CacheKind.VIDEOS.ordinal])
    amounts.target(emptyMap())
    amounts.advance(0.5f)
    assertEquals(40L, amounts.scale)
    assertEquals(20L, amounts.values.sum())
    amounts.advance(1f)
    assertEquals(0L, amounts.values.sum())
  }
}
