package io.github.kerynex.android.base

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderTimeTest {
  @Test fun navigateOnlyToTheVerifiedMessageAndThread() {
    val row = io.github.kerynex.android.client.FollowItem(7, 33, root = 19)
    assertEquals("chat/7?messageId=33&threadRoot=19", reminderRoute(row, "7", 33, 19, false))
    assertNull(reminderRoute(row, "8", 33, 19, false))
    assertNull(reminderRoute(row, "7", 33, 17, false))
    assertNull(reminderRoute(row, "7", 33, 19, true))
    assertEquals("chat/7?messageId=33&threadRoot=33", reminderRoute(row.copy(root = 33), "7", 33, null, false))
  }

  @Test fun rejectAmbiguousOrMissingHours() {
    val zone = ZoneId.of("America/New_York")
    assertNull(reminderMillis(LocalDateTime.parse("2030-03-10T02:30"), zone, 0))
    assertNull(reminderMillis(LocalDateTime.parse("2030-11-03T01:30"), zone, 0))
  }

  @Test fun keepTheSameInstantAcrossZonesAndRejectPastTimes() {
    val time = LocalDateTime.parse("2030-01-01T09:00")
    val instant = checkNotNull(reminderMillis(time, ZoneId.of("Asia/Shanghai"), 0))
    assertEquals(instant, reminderMillis(time.minusHours(8), ZoneId.of("UTC"), 0))
    assertNull(reminderMillis(time, ZoneId.of("Asia/Shanghai"), instant))
  }
}
