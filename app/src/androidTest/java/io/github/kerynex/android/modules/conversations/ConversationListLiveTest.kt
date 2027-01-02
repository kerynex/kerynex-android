package io.github.kerynex.android.modules.conversations

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.core.ConversationType
import io.github.kerynex.android.*
import io.github.kerynex.android.R
import io.github.kerynex.android.core.*
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.ktv.dpf
import androidx.core.view.ViewCompat
import io.github.kerynex.android.modules.main.HomeActivity
import io.github.kerynex.android.modules.main.MessageRefreshLayout
import io.github.kerynex.android.widgets.*
import org.junit.Assert.*
import org.junit.Test

class ConversationListLiveTest {
  private fun conversation(id: String) = ConversationData(
    id, ConversationType.CONVERSATION_TYPE_PRIVATE, 7, "Chat $id", null, 1, 1, "preview", false, 1
  )

  @Test
  fun chatsUseNormalNavigationAndReturnToTheSameList() = onHost {
    val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
    check(!SecureStorage(context).hasTokens())
    val db = io.github.kerynex.android.local.LocalDataStore(context)
    val id = "920001000015"
    val home = HomeActivity()
    try {
      db.upsertConversation(conversation(id).copy(lastMessageTime = System.currentTimeMillis()))
      onActivity { it.stack.replaceRoot(home, emptyList(), true) }
      repeat(2) {
        awaitView("conversation ready") { stack.currentActivity === home && front.text("Chat $id")?.isShown == true }
        onActivity { host ->
          var row: View = checkNotNull(host.front.text("Chat $id"))
          while (!row.isClickable) row = row.parent as View
          assertTrue(row.performClick())
        }
        awaitView("chat presented") {
          stack.currentActivity is io.github.kerynex.android.modules.chat.ChatActivity && front.isLaidOut
        }
        onActivity { host ->
          val chat = checkNotNull(host.stack.currentActivity)
          assertNull(chat.origin)
          assertNull(chat.originReady)
          host.onBackPressedDispatcher.onBackPressed()
        }
        awaitView("same list restored") { stack.currentActivity === home && front.text("Chat $id")?.isShown == true }
      }
    } finally {
      db.deleteHistory(id.toLong(), 1L)
    }
  }

  @Test
  fun draftPendingAndFailureAreLocalized() = onMain { context ->
    val chat = conversation("100")
    val message = LocalMessageData(1, "100", null, 7, MessageContent.Text("hi"), null, 2, MessageSendState.SENDING)
    assertEquals(context.getString(R.string.conversations_sending, "hi"), chat.copy(localPreview = message)
      .localizedPreviewText(context))
    assertEquals(context.getString(R.string.conversations_send_failed, "hi"),
      chat.copy(localPreview = message.copy(sendState = MessageSendState.FAILED))
        .localizedPreviewText(context))
    assertEquals(context.getString(R.string.conversations_draft, "draft"), chat.copy(draft = "draft")
      .localizedPreviewText(context))
  }

  @Test
  fun gesturesSlideActionsBehindNavigationEvenWithoutScrollRange() = onHost {
    onActivity { host ->
      host.stack.run {
        close()
        bind(HomeActivity(), emptyList())
        start()
      }
    }
    awaitView("message list laid out") {
      front.tree().any { it is MessageRefreshLayout && it.isLaidOut }
    }
    fun gesture(direction: Int, horizontal: Boolean = false) {
      onActivity { host ->
        val refresh = host.front.tree().filterIsInstance<MessageRefreshLayout>().first()
        val list = refresh.tree().filterIsInstance<RecyclerListView>().first()
        assertFalse(list.canScrollVertically(-1) || list.canScrollVertically(1))
        val distance = direction * ViewConfiguration.get(host).scaledTouchSlop * 3f
        val down = SystemClock.uptimeMillis()
        fun dispatch(action: Int, dx: Float, dy: Float) {
          val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, refresh.width / 2f + dx, refresh.height / 2f + dy, 0)
          refresh.dispatchTouchEvent(event)
          event.recycle()
        }
        dispatch(MotionEvent.ACTION_DOWN, 0f, 0f)
        val dx = if (horizontal) distance * 2 else 0f
        dispatch(MotionEvent.ACTION_MOVE, dx, distance)
        dispatch(MotionEvent.ACTION_CANCEL, dx, distance)
      }
    }
    gesture(-1, horizontal = true)
    onActivity { assertTrue(it.button(R.string.menu_actions).isClickable) }
    gesture(-1)
    awaitView("translated below messages") {
      val fab = button(R.string.menu_actions)
      !fab.isClickable && fab.y >= (fab.parent as View).height && 1f == fab.scaleX && 1f == fab.scaleY
    }
    gesture(1)
    awaitView("translated back into messages") {
      val fab = button(R.string.menu_actions)
      fab.isClickable && 0f == fab.translationY && 1f == fab.scaleX && 1f == fab.scaleY
    }
    gesture(-1)
    gesture(1)
    awaitView("reversed without a jump") { 0f == button(R.string.menu_actions).translationY }
  }

  @Test
  fun floatingMenuShowsScanFriendGroupAndClosesOnBack() = onHost {
    onActivity { host ->
      host.stack.run {
        close()
        bind(HomeActivity(), emptyList())
        start()
      }
    }
    awaitView("actions button") {
      front.tree()
        .any { it.contentDescription == getString(R.string.menu_actions) && it.isShown }
    }
    onActivity { host ->
      val bar = checkNotNull(host.front.text(host.getString(R.string.tab_chats))).parent as View
      val stage = host.front.tree().filterIsInstance<ViewPager2>().first().parent as View
      assertSame(stage.parent, bar.parent)
      assertEquals(4.dpf, bar.elevation, 0f)
      assertEquals(bar.top, stage.bottom)
      host.button(R.string.menu_actions).performClick()
    }
    awaitView("scan, add friend, create group") {
      val scan = front.text(getString(R.string.menu_scan))
      val friend = front.text(getString(R.string.contacts_add_friend))
      val group = front.text(getString(R.string.create_group_title))
      null != scan && null != friend && null != group && scan.isShown && friend.isShown && group.isShown &&
        scan.bottom <= friend.top && friend.bottom <= group.top
    }
    onActivity { it.onBackPressedDispatcher.onBackPressed() }
    awaitView("menu collapsed") {
      front.text(getString(R.string.menu_scan))?.isShown == false
    }
  }

  @Test
  fun tabsRenderAndPassBackToTheHostWithoutSwitchingToChats() = onHost {
    onActivity { host ->
      host.stack.run {
        close()
        bind(HomeActivity(), emptyList())
        start()
      }
    }
    val tabs = listOf(R.string.tab_chats, R.string.tab_contacts, R.string.tab_discover, R.string.tab_me)
    val titles = listOf(R.string.search_placeholder, R.string.contacts_group_chats, R.string.agents_title, R.string.settings_account)
    tabs.forEachIndexed { index, tab ->
      onActivity { host ->
        val control = host.front.tree()
          .filterIsInstance<TextView>()
          .first { it.isClickable && tab == (it.getTag(R.id.localized_text) as? Caption)?.key }
        assertTrue(control.performClick())
      }
      awaitView("page $index") {
        val pager = front.tree()
          .filterIsInstance<ViewPager2>()
          .first()
        val shown = if (0 == index) {
          front.tree()
            .any { it.isShown && getString(titles[index]) == it.contentDescription }
        } else {
          null != front.text(getString(titles[index]))
        }
        index == pager.currentItem && ViewPager2.SCROLL_STATE_IDLE == pager.scrollState && shown
      }
      onActivity { host ->
        val home = host.stack.currentActivity as HomeActivity
        val pager = host.front.tree()
          .filterIsInstance<ViewPager2>()
          .first()
        assertFalse(home.interceptBack())
        assertFalse(host.stack.onBackPressed())
        assertEquals(index, pager.currentItem)
        if (R.string.tab_chats == tab || R.string.tab_discover == tab) {
          val hint = if (R.string.tab_chats == tab) R.string.search_placeholder else R.string.agents_search
          val search = host.button(hint)
          val header = search.parent as Actionbar
          assertEquals(58.dpi, header.height)
          assertEquals(4.dpf, header.elevation, 0f)
          assertTrue(search.isClickable)
          if (R.string.tab_discover == tab) {
            val create = host.button(R.string.agent_create)
            val title = checkNotNull(header.text(host.getString(R.string.agents_title)))
            assertSame(title, header.getChildAt(0))
            assertSame(create, header.getChildAt(1))
            assertSame(search, header.getChildAt(2))
            assertEquals(search.top, create.top)
            assertTrue(create.isClickable)
          }
        }
      }
      if (R.string.tab_contacts == tab) {
        val groups = R.string.contacts_group_chats
        val contacts = R.string.contacts_section_contacts
        fun branch(title: Int, expanded: Boolean, toggle: Boolean = false) {
          val key = "section-$title"
          awaitView("directory $key expanded=$expanded") {
            val list = front.tree()
              .filterIsInstance<RecyclerListView>()
              .firstOrNull { R.id.home_contacts_list == it.id && it.isShown } ?: return@awaitView false
            val rows = list.adapter as? RowsAdapter ?: return@awaitView false
            if (!rows.ready(list) || list.isAnimating) {
              return@awaitView false
            }
            val position = rows.currentList.indexOfFirst { key == it.id }
            if (0 > position) {
              return@awaitView false
            }
            // Expanded groups can push the Contacts heading outside the viewport.
            val item = list.findViewHolderForAdapterPosition(position)?.itemView
            if (null == item) {
              list.scrollToPosition(position)
              return@awaitView false
            }
            val row = item.text(getString(title))?.parent as? View ?: return@awaitView false
            val state = if (expanded) R.string.contacts_expanded else R.string.contacts_collapsed
            assertTrue(front.tree().any { getString(R.string.group_chats_create) == it.contentDescription && it.isShown })
            assertFalse(list.tree().any { it is android.widget.EditText })
            if (getString(state) != ViewCompat.getStateDescription(row)) {
              return@awaitView false
            }
            assertEquals(1, front.tree()
              .count { it is ViewPager2 })
            if (toggle) {
              assertTrue(row.performClick())
            }
            true
          }
        }
        branch(R.string.contacts_new_friends, expanded = false, toggle = true)
        branch(R.string.contacts_new_friends, expanded = true)
        branch(contacts, expanded = true)
        branch(groups, expanded = false, toggle = true)
        branch(groups, expanded = true)
        branch(contacts, expanded = true, toggle = true)
        branch(contacts, expanded = false)
        branch(groups, expanded = true, toggle = true)
        branch(groups, expanded = false)
        branch(contacts, expanded = false, toggle = true)
        branch(contacts, expanded = true)
      }
    }
  }
}
