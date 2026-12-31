package io.github.kerynex.android.modules.contacts

import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.view.ViewCompat
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.onMain
import io.github.kerynex.android.text
import io.github.kerynex.android.tree
import io.github.kerynex.android.widgets.ACTION_BAR_ELEVATION
import org.junit.Assert.*
import org.junit.Test

class ContactsBarTest {
  @Test
  fun inboxBadgeUsesOverflowAndClearsAlongsideTheHomeDot() = onMain { context ->
    var opened = false
    val tab = TextView(context)
    val dot = ContactsDot(tab)
    dot.update(100)
    val header = ContactsBar(context, { opened = true }, {})
    header.requests(dot.count)
    assertNotNull(header.root.text(context.getString(R.string.unread_overflow)))
    val inbox = header.root.tree()
      .filterIsInstance<ImageButton>()
      .first { context.getString(R.string.contacts_friend_requests) == it.contentDescription }
    for (count in listOf(1, 99, 100, 0)) {
      dot.update(count)
      header.requests(count)
      assertEquals(count, dot.count)
      assertEquals(ViewCompat.getStateDescription(tab), ViewCompat.getStateDescription(inbox))
      if (0 < count) {
        val label = if (99 < count) { context.getString(R.string.unread_overflow) } else { count.toString() }
        assertEquals(context.getString(R.string.contacts_pending_count, count), ViewCompat.getStateDescription(inbox))
        assertEquals(View.VISIBLE, checkNotNull(header.root.text(label)).visibility)
      } else {
        assertNull(ViewCompat.getStateDescription(inbox))
        assertNull(header.root.text(context.getString(R.string.unread_overflow)))
      }
    }
    assertTrue(inbox.performClick())
    assertTrue(opened)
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
    val action = buttons.single { context.getString(R.string.contacts_add_friend) == it.contentDescription }
    assertTrue(action.performClick())
    assertTrue(added)
  }
}
