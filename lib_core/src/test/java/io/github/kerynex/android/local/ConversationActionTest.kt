package io.github.kerynex.android.local

import android.app.Application
import android.content.Context
import com.shared.v1.ConversationActionType.CONVERSATION_ACTION_TYPE_DELETE
import com.shared.v1.ConversationActionType.CONVERSATION_ACTION_TYPE_MUTE
import com.shared.v1.ConversationActionType.CONVERSATION_ACTION_TYPE_UNMUTE
import io.github.kerynex.android.core.LocalMessageData
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessageSendState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ConversationActionTest {
  private lateinit var context: Context
  private lateinit var store: LocalDataStore

  @Before
  fun setUp() {
    context = RuntimeEnvironment.getApplication()
    context.deleteDatabase("kerynex.db")
    store = LocalDataStore(context)
  }

  @After
  fun tearDown() {
    store.close()
    context.deleteDatabase("kerynex.db")
  }

  @Test
  fun hidingKeepsHistoryAndOnlyANewMessageReopensTheThread() {
    store.upsertMessage(message(1))
    store.applyConversationAction(12, CONVERSATION_ACTION_TYPE_DELETE, clearMessages = false)
    assertNull(store.getConversation(12))
    assertEquals(1, store.listMessages(12).size)
    store.applyConversationAction(12, CONVERSATION_ACTION_TYPE_MUTE, clearMessages = false)
    assertNull(store.getConversation(12))
    store.applyConversationAction(12, CONVERSATION_ACTION_TYPE_UNMUTE, clearMessages = false)
    store.upsertMessage(message(1))
    assertNull(store.getConversation(12))
    store.upsertMessage(message(2))
    assertEquals(2L, store.getConversation(12)?.lastMessageId)
  }

  @Test
  fun clearingKeepsDraftsUnsentMessagesAndAnythingAfterTheConfirmationBoundary() {
    store.upsertMessages(listOf(message(1), message(2)))
    store.saveDraft("12", "draft", emptyList())
    val pending = LocalMessageData(100, "12", null, 2, MessageContent.Text("pending"), null, 5, MessageSendState.SENDING)
    store.upsertLocalMessage(pending)
    store.upsertLocalMessage(pending.copy(clientMessageId = 101, serverMessageId = 1, sendState = MessageSendState.SENT))
    val version = store.historyVersion(12)
    store.deleteHistory(12, 1)
    assertFalse(store.acceptHistory(12, version, listOf(message(1))))
    assertEquals(listOf(2L), store.listMessages(12)
      .map { it.messageId })
    assertNull(store.getLocalMessage(101))
    assertEquals(100L, store.getLocalMessage(100)?.clientMessageId)
    store.applyConversationAction(12, CONVERSATION_ACTION_TYPE_DELETE, clearMessages = true)
    assertTrue(store.listMessages(12)
      .isEmpty())
    assertEquals("draft", store.getDraft("12").first)
    assertNull(store.getLocalMessage(100))
    assertNull(store.getConversation(12))
  }

  @Test
  fun lateDeleteConfirmationDoesNotHideAnIncomingMessage() {
    store.upsertMessages(listOf(message(1), message(2)))
    assertFalse(store.applyConversationAction(12, CONVERSATION_ACTION_TYPE_DELETE, clearMessages = true, deleteThrough = 1))
    assertEquals(2L, store.getConversation(12)?.lastMessageId)
    assertEquals(listOf(2L), store.listMessages(12)
      .map { it.messageId })
  }

  private fun message(id: Long) = MessageData(
    conversationId = "12",
    messageId = id,
    senderId = 7,
    content = MessageContent.Text(id.toString()),
    replyToMessageId = null,
    replyContext = null,
    createdAt = id,
    edited = false,
    recalled = false
  )
}
