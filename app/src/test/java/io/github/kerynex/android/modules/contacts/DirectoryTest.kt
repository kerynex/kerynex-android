package io.github.kerynex.android.modules.contacts

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryTest {
  @Test
  fun directoryStartsWithOnlyContactsExpanded() {
    val initial = DirectoryExpansion()
    assertFalse(initial.requests)
    assertFalse(initial.groups)
    assertTrue(initial.contacts)
  }

}
