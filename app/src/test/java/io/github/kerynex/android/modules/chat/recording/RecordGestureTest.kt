package io.github.kerynex.android.modules.chat.recording

import io.github.kerynex.android.modules.chat.recording.RecordGesture.Phase
import io.github.kerynex.android.modules.chat.recording.RecordGesture.Result
import org.junit.Assert.assertEquals
import org.junit.Test

class RecordGestureTest {
  private val gesture = RecordGesture()
    .apply { this.down(300f, 500f, 150f, 64f) }

  @Test
  fun tapOnlySwitchesModeAndLateHoldDoesNothing() {
    assertEquals(Result.TAP, gesture.release(300f, 500f))
    gesture.hold()
    assertEquals(Phase.IDLE, gesture.phase)
    assertEquals(Result.NONE, gesture.release(300f, 500f))
  }

  @Test
  fun releaseAfterHoldSendsOnlyOnce() {
    gesture.hold()
    assertEquals(Result.SEND, gesture.release(151f, 437f))
    assertEquals(Result.NONE, gesture.release(151f, 437f))
  }

  @Test
  fun finalMotionIsCheckedEvenIfMoveEventsWereCoalesced() {
    gesture.hold()
    assertEquals(Result.CANCEL, gesture.release(150f, 436f))
    assertEquals(Phase.IDLE, gesture.phase)
    assertEquals(Result.NONE, gesture.release(300f, 500f))
  }

  @Test
  fun lockPersistsUntilExplicitStop() {
    gesture.hold()
    assertEquals(Result.LOCK, gesture.move(300f, 436f))
    assertEquals(Result.NONE, gesture.release(135f, 500f))
    assertEquals(Phase.LOCKED, gesture.phase)
    gesture.reset()
    assertEquals(Phase.IDLE, gesture.phase)
  }

  @Test
  fun diagonalSlideCannotAccidentallyLock() {
    gesture.hold()
    assertEquals(Result.NONE, gesture.move(225f, 436f))
    assertEquals(0.5f, gesture.left, 0f)
    assertEquals(1f, gesture.up, 0f)
    assertEquals(Result.CANCEL, gesture.move(150f, 436f))
  }

  @Test
  fun fastSwipeBeforeRecordingAndPointerCancellationDoNotSend() {
    assertEquals(Result.CANCEL, gesture.move(300f, 435f))
    gesture.down(300f, 500f, 150f, 64f)
    gesture.hold()
    gesture.reset()
    assertEquals(Result.NONE, gesture.release(300f, 500f))
  }
}
