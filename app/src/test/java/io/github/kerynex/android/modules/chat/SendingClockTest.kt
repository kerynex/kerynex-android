package io.github.kerynex.android.modules.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class SendingClockTest {
  @Test
  fun twoSecondsPerTurnWithAContinuousHourHand() {
    assertEquals(120f, SendingClock.hour(SendingClock.minute(0L)), 0f)
    assertEquals(180f, SendingClock.minute(1_000L), 0f)
    assertEquals(135f, SendingClock.hour(SendingClock.minute(1_000L)), 0f)
    assertEquals(360f, SendingClock.minute(2_000L), 0f)
    assertEquals(150f, SendingClock.hour(SendingClock.minute(2_000L)), 0f)
    assertEquals(120f, SendingClock.hour(SendingClock.minute(23_999L)) % 360f, .02f)
    assertEquals(0f, SendingClock.minute(24_000L), 0f)
    assertEquals(SendingClock.minute(32L), SendingClock.minute(24_000L * 100_000L + 32L), 0f)
  }
}
