package io.github.kerynex.android.modules.contacts

import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.view.ViewCompat
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.onMain
import io.github.kerynex.android.tree
import io.github.kerynex.android.widgets.ACTION_BAR_ELEVATION
import org.junit.Assert.*
import org.junit.Test

class ContactsBarTest {
  @Test
  fun countsStayLeftAlignedAndTheBadgeTracksTheFilteredInbox() = onMain { context ->
    val tab = TextView(context)
    val dot = ContactsDot(tab)
    val section = DirectorySection(context, R.string.contacts_new_friends,
      io.github.kerynex.android.widgets.Glyph.ADD_FRIEND, false) {}
    val count = section.root.getChildAt(0) as TextView
    for (n in listOf(0, 1, 99999)) {
      section.count(n)
      dot.update(n)
      assertEquals(n.toString(), count.text.toString())
      assertEquals(n, dot.count)
      assertEquals(n == 0, ViewCompat.getStateDescription(tab) == null)
      assertTrue(count.minWidth >= count.paint.measureText("99999"))
    }
    assertTrue(section.root.performClick())
    assertTrue(section.expanded)
    dot.close()
  }

  @Test
  fun elevatedHeaderShowsOneTitleAndAlwaysOffersAddFriend() = onMain { context ->
    var added = false
    val header = ContactsBar(context, {}) { added = true }
    assertEquals(ACTION_BAR_ELEVATION.dpf, header.root.elevation, 0f)
    val title = header.root.tree()
      .filterIsInstance<TextView>()
      .single { View.VISIBLE == it.visibility }
    assertEquals(context.getString(R.string.tab_contacts), title.text.toString())
    val buttons = header.root.tree()
      .filterIsInstance<ImageButton>()
      .toList()
    assertEquals(2, buttons.size)
    assertTrue(buttons.any { context.getString(R.string.group_chats_create) == it.contentDescription })
    val action = buttons.single { context.getString(R.string.contacts_add_friend) == it.contentDescription }
    assertTrue(action.performClick())
    assertTrue(added)
  }
}
