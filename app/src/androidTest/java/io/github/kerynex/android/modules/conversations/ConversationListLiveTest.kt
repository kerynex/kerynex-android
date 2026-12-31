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
import io.github.kerynex.android.modules.contacts.DirectoryPager
import io.github.kerynex.android.modules.main.HomeActivity
import io.github.kerynex.android.modules.main.MessageRefreshLayout
import io.github.kerynex.android.modules.search.MessageSearchHeader
import io.github.kerynex.android.widgets.*
import org.junit.Assert.*
import org.junit.Test

class ConversationListLiveTest {
  private fun conversation(id: String) = ConversationData(
    id, ConversationType.CONVERSATION_TYPE_PRIVATE, 7, "Chat $id", null, 1, 1, "preview", false, 1
  )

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
  fun searchHeaderKeepsPillAlignedWhileTheNameFades() = onMain { context ->
    val header = MessageSearchHeader(context)
    val brand = checkNotNull(header.root.text(context.getString(R.string.app_name)))
    for (width in listOf(320.dpi, 412.dpi)) {
      header.root.run {
        measure(
          View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        layout(0, 0, measuredWidth, measuredHeight)
      }
      val pill = header.pill
      val left = pill.left
      assertEquals(width - 2 * 12.dpi, pill.width)
      assertEquals(44.dpi, pill.height)
      assertTrue(brand.bottom <= pill.top)
      header.setExpansion(.34f)
      assertEquals(.5f, brand.alpha, .001f)
      assertTrue(0f > brand.translationY)
      assertTrue(1f > brand.scaleX)
      assertEquals(left, pill.left)
      header.setExpansion(1f)
      assertEquals(0f, brand.alpha, 0f)
      header.setExpansion(0f)
      assertEquals(0f, brand.translationY, 0f)
      assertEquals(1f, pill.alpha, 0f)
      assertEquals(1f, brand.alpha, 0f)
    }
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
        index == pager.currentItem && ViewPager2.SCROLL_STATE_IDLE == pager.scrollState && null != front.text(getString(titles[index]))
      }
      onActivity { host ->
        val home = host.stack.currentActivity as HomeActivity
        val pager = host.front.tree()
          .filterIsInstance<ViewPager2>()
          .first()
        assertFalse(home.interceptBack())
        assertFalse(host.stack.onBackPressed())
        assertEquals(index, pager.currentItem)
      }
      if (R.string.tab_contacts == tab) {
        val sections = listOf(R.string.contacts_section_contacts, R.string.contacts_group_chats)
        val actions = listOf(R.string.contacts_add_friend, R.string.group_chats_create)
        for (section in listOf(1, 0)) {
          onActivity { host ->
            val control = host.front.tree()
              .filterIsInstance<TextView>()
              .first { sections[section] == (it.getTag(R.id.localized_text) as? Caption)?.key }
            assertTrue(control.performClick())
          }
          awaitView("directory section $section") {
            val inner = front.tree()
              .filterIsInstance<DirectoryPager>()
              .first().pager
            section == inner.currentItem && ViewPager2.SCROLL_STATE_IDLE == inner.scrollState &&
              front.tree()
                .any { getString(actions[section]) == it.contentDescription && it.isShown }
          }
        }
      }
    }
  }
}
