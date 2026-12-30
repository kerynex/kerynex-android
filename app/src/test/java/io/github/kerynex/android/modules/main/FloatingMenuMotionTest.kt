package io.github.kerynex.android.modules.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingMenuMotionTest {
  @Test
  fun staggerStartsAtTheButtonAndClosesFromTheTop() {
    val start = FloatingMenuMotion()
    val early = start.towards(true, 0.2f)
    assertTrue(0f < early.group)
    assertEquals(0f, early.scan, 0.0001f)
    val open = start.towards(true, 1f)
    val middle = start.towards(true, .25f)
    assertTrue(middle.scan < middle.friend && middle.friend < middle.group)
    assertEquals(FloatingMenuMotion(1f, 1f, 1f, 1f, 1f), open)
    val closing = open.towards(false, 0.15f)
    assertTrue(closing.scan < closing.friend && closing.friend < closing.group)
    assertEquals(start, open.towards(false, 1f))
    assertEquals(closing.scan, closing.towards(true, 0f).scan, 0.0001f)
  }
}
