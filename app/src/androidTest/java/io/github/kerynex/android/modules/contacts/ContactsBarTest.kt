package io.github.kerynex.android.modules.contacts

import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.view.ViewCompat
import io.github.kerynex.android.R
import io.github.kerynex.android.onMain
import io.github.kerynex.android.text
import io.github.kerynex.android.tree
import org.junit.Assert.*
import org.junit.Test

class ContactsBarTest {
  @Test
  fun inboxBadgeUsesOverflowAndClearsAlongsideTheHomeDot() = onMain { context ->
    var opened = false
    val tab = TextView(context)
    val dot = ContactsDot(tab)
    dot.update(100)
    val header = ContactsBar(context, {}, { opened = true }, {})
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
  fun addGlyphFollowsPagerOffsetAndSelectedAction() = onMain { context ->
    val header = ContactsBar(context, {}, {}, {})
    val action = header.root.tree()
      .filterIsInstance<ImageButton>()
      .first { it.drawable is ContactsAddDrawable }
    assertEquals(context.getString(R.string.contacts_add_friend), action.contentDescription)
    for (position in listOf(0f, .25f, .8f, .5f, 1f)) {
      header.slide(position)
      assertEquals(position, (action.drawable as ContactsAddDrawable).progress, 0f)
    }
    header.selectTab(1)
    assertEquals(context.getString(R.string.group_chats_create), action.contentDescription)
  }
}
