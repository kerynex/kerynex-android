package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.local.*
import org.junit.Assert.*
import org.junit.Test

class ReadingPositionTest {
  @Test
  fun isolatesAccountsServersAndChats() {
    val first = readingKey("https://one", 7, "42")
    assertNotEquals(first, readingKey("https://two", 7, "42"))
    assertNotEquals(first, readingKey("https://one", 8, "42"))
    assertNotEquals(first, readingKey("https://one", 7, "41"))
  }

  @Test
  fun acceptsNegativeOffsetsAndIgnoresCorruptPositions() {
    assertEquals(ReadingPosition(49, -72), ReadingPosition.parse("49:-72"))
    listOf(null, "0:0", "-1:8", "49", "oops", "1:2:3")
      .forEach { assertNull(ReadingPosition.parse(it)) }
  }

  @Test
  fun resolvesHeadersDeletionAndIncomingRows() {
    val rows = listOf(null, 72L, 70L, null, 65L, 60L)
    assertEquals(4, nearestMessage(rows, 65))
    assertEquals(4, nearestMessage(rows, 66))
    assertEquals(1, nearestMessage(rows, 100))
    assertEquals(-1, nearestMessage(listOf(null), 1))
  }

  @Test
  fun keyboardExcludesNavigation() {
    assertEquals(810, keyboardHeight(900, 90))
    assertEquals(0, keyboardHeight(0, 90))
    assertEquals(0, keyboardHeight(80, 90))
  }
}
