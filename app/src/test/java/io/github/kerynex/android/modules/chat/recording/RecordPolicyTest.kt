package io.github.kerynex.android.modules.chat.recording

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordPolicyTest {
  @Test
  fun startupTimeDoesNotCountTowardsMinimumRecording() {
    assertFalse(RecordPolicy.canFinish(0L, 4_000L))
    assertFalse(RecordPolicy.canFinish(3_000L, 3_499L))
    assertTrue(RecordPolicy.canFinish(3_000L, 3_500L))
  }

  @Test
  fun acceptsOnlyValidVoiceAndVideoTracksWithinLimits() {
    assertTrue(RecordPolicy.accepts(false, true, false, 500, 1024))
    assertTrue(RecordPolicy.accepts(true, true, true, 60_000, RecordPolicy.MAX_BYTES))
    assertFalse(RecordPolicy.accepts(true, false, true, 1000, 1024))
    assertFalse(RecordPolicy.accepts(true, true, false, 1000, 1024))
    assertFalse(RecordPolicy.accepts(false, false, false, 1000, 1024))
    assertFalse(RecordPolicy.accepts(false, true, false, 499, 1024))
    assertFalse(RecordPolicy.accepts(true, true, true, 1000, RecordPolicy.MAX_BYTES + 1))
    assertFalse(RecordPolicy.accepts(true, true, true, 1000, 0))
  }

  @Test
  fun signedOutOrReplacedSessionsCannotSendAnEarlierRecording() {
    assertFalse(RecordPolicy.sameSession("", ""))
    assertFalse(RecordPolicy.sameSession("previous", ""))
    assertFalse(RecordPolicy.sameSession("previous", "next"))
    assertTrue(RecordPolicy.sameSession("current", "current"))
  }
}
