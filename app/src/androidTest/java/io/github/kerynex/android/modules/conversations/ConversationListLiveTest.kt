package io.github.kerynex.android.modules.conversations

import android.widget.TextView
import androidx.viewpager2.widget.ViewPager2
import com.shared.v1.ConversationType
import io.github.kerynex.android.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.modules.main.HomeActivity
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
    assertEquals(context.getString(R.string.conversations_sending, "hi"), chat.copy(localPreview = message).localizedPreviewText(context))
    assertEquals(context.getString(R.string.conversations_send_failed, "hi"),
      chat.copy(localPreview = message.copy(sendState = MessageSendState.FAILED)).localizedPreviewText(context))
    assertEquals(context.getString(R.string.conversations_draft, "draft"), chat.copy(draft = "draft").localizedPreviewText(context))
  }

  @Test
  fun tabsAndConversationsRender() = onHost {
    onActivity { host ->
      host.stack.run {
        close()
        bind(HomeActivity(), emptyList())
        start()
      }
    }
    val tabs = listOf(R.string.tab_chats, R.string.tab_contacts, R.string.tab_discover, R.string.tab_me)
    val titles = listOf(R.string.conversations_title, R.string.contacts_new_friends, R.string.agents_title, R.string.settings_title)
    tabs.forEachIndexed { index, tab ->
      onActivity { host ->
        val control = host.front.tree().filterIsInstance<TextView>().first { it.isClickable && it.text == host.getString(tab) }
        assertTrue(control.performClick())
      }
      awaitView("page $index") {
        val pager = front.tree().filterIsInstance<ViewPager2>().first()
        index == pager.currentItem && ViewPager2.SCROLL_STATE_IDLE == pager.scrollState && null != front.text(getString(titles[index]))
      }
    }
  }
}
