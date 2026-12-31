package io.github.kerynex.android.modules.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerHeightTest {
  @Test
  fun normalMotionAndPanelHandoffsShareOneBottomInset() {
    val height = ComposerHeight(500)
    assertEquals(0, height.reserved)
    height.report(680)
    height.showEmoji()
    height.report(200)
    height.report(0)
    assertEquals(680, height.reserved)
    height.requestKeyboard()
    height.report(0)
    assertTrue(height.waiting)
    assertEquals(680, height.reserved)
    height.report(720)
    assertFalse(height.waiting)
    assertEquals(720, height.reserved)
    height.report(0)
    assertEquals(0, height.reserved)
    height.showEmoji()
    assertEquals(720, height.reserved)
  }

  @Test
  fun transientZeroDuringKeyboardHandoffPreservesPanelHeight() {
    val height = ComposerHeight(680)
    height.showEmoji()
    height.requestKeyboard()
    height.report(680, panelVisible = true)
    height.report(0, panelVisible = true)
    assertEquals(680, height.reserved)
    height.report(680, panelVisible = true)
    assertEquals(680, height.reserved)
    height.report(0, panelVisible = false)
    assertEquals(0, height.reserved)
  }

  @Test
  fun interruptedHandoffAndFloatingKeyboardDoNotStackInsets() {
    val height = ComposerHeight(500)
    height.showEmoji()
    height.requestKeyboard()
    height.showEmoji()
    height.report(600)
    assertTrue(height.emoji)
    assertFalse(height.waiting)
    assertEquals(500, height.reserved)
    height.requestKeyboard()
    height.reset()
    assertFalse(height.waiting)
    assertFalse(height.emoji)
    assertEquals(0, height.reserved)
  }
}
