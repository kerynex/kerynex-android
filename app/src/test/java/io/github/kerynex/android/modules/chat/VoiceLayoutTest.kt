package io.github.kerynex.android.modules.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceLayoutTest {
  @Test
  fun durationRoundsUpWithAMinimumOfOneSecond() {
    assertEquals(1, voiceSeconds(-1))
    assertEquals(1, voiceSeconds(0))
    assertEquals(1, voiceSeconds(1000))
    assertEquals(2, voiceSeconds(1001))
    assertEquals(2147484, voiceSeconds(Int.MAX_VALUE))
  }

  @Test
  fun voiceTrackShrinksOnlyWhenTheRowRunsOutOfSpace() {
    fun slot(width: Int, caption: Int) = voiceSlot(width, caption, 6, 48, 108)
    assertEquals(VoiceSlot(48, 108, 162), slot(300, 30))
    assertEquals(VoiceSlot(62, 108, 176), slot(300, 62))
    assertEquals(VoiceSlot(62, 72, 140), slot(140, 62))
    assertEquals(VoiceSlot(48, 48, 102), slot(102, 200))
    for (available in 0..300) {
      val row = slot(available, 128)
      assertTrue(row.width in 0..available)
      val minimum = minOf(48, maxOf(0, available - 6) / 2)
      assertTrue(row.label >= minimum)
      assertTrue(row.track in minimum..108)
    }
  }
}
