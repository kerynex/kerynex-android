package io.github.kerynex.android.modules.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirectPeerTest {
  @Test
  fun eitherParticipantCanOpenANewDirectChat() {
    val id = (37L shl 32) or 19L
    assertEquals(19, directPeerId(id, 37))
    assertEquals(37, directPeerId(id, 19))
    assertNull(directPeerId(id, 7))
    assertNull(directPeerId(id, 0))
    assertNull(directPeerId(19L, 19))
    assertNull(directPeerId(37L shl 32, 37))
  }
}
