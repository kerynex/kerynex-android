package io.github.kerynex.android.modules.contacts

import io.github.kerynex.android.core.GroupData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class DirectoryTest {
  @Test
  fun swipesStayInsideTheDirectoryUntilTheOuterEdge() {
    val first = { direction: Int -> 1 == direction }
    val second = { direction: Int -> -1 == direction }
    assertEquals(DirectoryDrag.WAIT, directoryDrag(4f, 8f, 8, first))
    assertEquals(DirectoryDrag.INNER, directoryDrag(12f, 26f, 8, first))
    assertEquals(DirectoryDrag.INNER, directoryDrag(-32f, 4f, 8, first))
    assertEquals(DirectoryDrag.OUTER, directoryDrag(32f, 4f, 8, first))
    assertEquals(DirectoryDrag.INNER, directoryDrag(32f, 4f, 8, second))
    assertEquals(DirectoryDrag.OUTER, directoryDrag(-32f, 4f, 8, second))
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
