package io.github.kerynex.android.modules.contacts

import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import io.github.kerynex.android.*
import io.github.kerynex.android.R
import io.github.kerynex.android.core.PendingFriendRequest
import io.github.kerynex.android.core.PendingRequestData
import io.github.kerynex.android.modules.friends.FriendRequestState
import io.github.kerynex.android.modules.friends.IgnoredRequests
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.widgets.Glyph
import io.github.kerynex.android.widgets.RecyclerListView
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DirectoryListTest {
  @Test
  fun countsReserveFiveDigitsBeforeTheIcon() = onMain { context ->
    val section = DirectorySection(context, R.string.contacts_new_friends, Glyph.ADD_FRIEND, false) {}
    val root = section.root
    val label = root.getChildAt(0) as android.widget.TextView
    val icon = root.getChildAt(1)
    val offsets = listOf(0, 1, 99999).map {
      section.count(it)
      root.measure(View.MeasureSpec.makeMeasureSpec(360.dpi, View.MeasureSpec.EXACTLY), 0)
      root.layout(0, 0, root.measuredWidth, root.measuredHeight)
      assertEquals(it.toString(), label.text.toString())
      assertTrue(label.width >= label.paint.measureText("99999"))
      assertEquals(8.dpi, icon.left - label.right)
      icon.left
    }
    assertEquals(1, offsets.distinct().size)
  }

  @Test
  fun ignoreSurvivesRestartButDoesNotCrossAccountsRequestsOrServices() = onMain { context ->
    val server = "test-${System.nanoTime()}"
    runBlocking { IgnoredRequests(context, server, 1).add(11) }
    assertEquals(setOf(11L), IgnoredRequests(context, server, 1).ids.value)
    assertTrue(IgnoredRequests(context, server, 2).ids.value.isEmpty())
    assertTrue(IgnoredRequests(context, "other", 1).ids.value.isEmpty())
  }

  @Test
  fun inlineRequestsPinAtTheTopAndCollapseWithoutNavigation() = onHost {
    lateinit var directory: ContactsActivity
    lateinit var list: RecyclerListView
    lateinit var cleanup: () -> Unit
    onActivity { host ->
      val contacts = host.providers.contacts.get()
      val inbox = host.providers.friendRequests.get()
      directory = ContactsActivity(host, contacts, inbox, {}, { _, _ -> }, DirectoryExpansion(requests = true))
      list = directory.root.tree().filterIsInstance<RecyclerListView>().first()
      host.addContentView(directory.root, android.view.ViewGroup.LayoutParams(-1, -1))
      cleanup = {
        directory.close()
        contacts.close()
        inbox.close()
      }
      directory.requests(FriendRequestState((1L..80L).map {
        PendingFriendRequest(PendingRequestData(it, 7, 1, null, 1, it), null)
      }, DirectoryPhase.READY))
    }
    awaitView("inline actions") {
      list.adapter?.itemCount == 83 && list.text(getString(R.string.friend_requests_ignore)) != null
    }
    onActivity { host ->
      val ignore = checkNotNull(list.text(host.getString(R.string.friend_requests_ignore)))
      val actions = ignore.parent as android.view.ViewGroup
      assertSame(ignore, actions.getChildAt(0))
      assertEquals(host.getString(R.string.friend_requests_reject), actions.getChildAt(1).contentDescription)
      assertEquals(host.getString(R.string.friend_requests_accept), actions.getChildAt(2).contentDescription)
      (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(42, 0)
    }
    awaitView("pinned New Friends") {
      list.text(getString(R.string.contacts_new_friends)) == null &&
        directory.root.text(getString(R.string.contacts_new_friends))?.isShown == true
    }
    onActivity { host ->
      val title = checkNotNull(directory.root.text(host.getString(R.string.contacts_new_friends)))
      assertTrue((title.parent as View).performClick())
    }
    awaitView("three headers after collapse") { list.adapter?.itemCount == 3 }
    onActivity { cleanup() }
  }
}
