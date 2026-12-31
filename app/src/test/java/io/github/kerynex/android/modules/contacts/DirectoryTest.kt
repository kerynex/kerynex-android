package io.github.kerynex.android.modules.contacts

import io.github.kerynex.android.core.GroupData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryTest {
  @Test
  fun directoryStartsWithOnlyContactsExpanded() {
    val initial = DirectoryExpansion()
    assertFalse(initial.groups)
    assertTrue(initial.contacts)
  }

  @Test
  fun groupFilterMatchesNamesAndDescriptionsWithoutReordering() {
    val design = GroupData(8, "Design", "", "Studio", 1, 1)
    val mobile = GroupData(9, "Mobile", "", "Android design reviews", 1, 1)
    val groups = listOf(design, mobile)
    assertSame(groups, filterGroups(groups, "  "))
    assertEquals(groups, filterGroups(groups, " DESIGN "))
    assertEquals(listOf(mobile), filterGroups(groups, "android"))
    assertEquals(emptyList<GroupData>(), filterGroups(groups, "missing"))
  }
}
