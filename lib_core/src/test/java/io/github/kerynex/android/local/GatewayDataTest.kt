package io.github.kerynex.android.local

import android.app.Application
import android.content.Context
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.GroupData
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import io.github.kerynex.android.core.MessageStreamPhase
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
class GatewayDataTest {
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
  fun relatedProfilesEnrichThreadsWithoutGrantingFriendshipOrOverwritingPrivateAliases() {
    val chat = (7L shl 32) or 2L
    val peer = ContactData(7, "peer", "New name", "photo", null)
    val stranger = ContactData(8, "stranger", "New user", "image", null)
    val group = GroupData(12, "Room", "cover", "", 7, 1)
    store.upsertContacts(listOf(peer.copy(nickname = "Old name", alias = "Private")))
    store.applyGatewayData(2, listOf(peer, stranger), emptyList(), stream(chat, 1))
    store.applyGatewayData(2, emptyList(), listOf(group, group.copy(groupId = 13, status = 2)), stream(12, 2))
    val friend = store.listContacts()
      .single()
    assertEquals("Private", friend.alias)
    assertEquals("New name", friend.nickname)
    assertEquals("New user", store.getUser(8)?.nickname)
    assertEquals("photo", store.getConversation(chat)?.avatarURL)
    assertEquals("Private", store.getConversation(chat)?.displayName)
    assertEquals(chat.toString(), store.searchConversations("Private")
      .single().conversationId)
    store.updateContactAlias(7, null)
    assertEquals("New name", store.getConversation(chat)?.displayName)
    assertEquals("Room", store.getConversation(12)?.displayName)
    assertEquals("cover", store.getGroup(12)?.avatarURL)
    assertNull(store.getGroup(13))
  }

  @Test
  fun recoveryEnumeratesAllUnfinishedMessagesAcrossChatsAndRejectsLateSnapshots() {
    val pending = (1L..24L)
      .map { stream(12, it) }
    store.upsertMessages(pending)
    store.upsertMessage(stream(13, 1))
    store.upsertMessage(stream(14, 1, MessageStreamPhase.ERROR))
    assertEquals(25, store.unfinishedStreams(null).size)
    assertEquals(listOf(13L to 1L), store.unfinishedStreams(13))

    val complete = stream(12, 24, MessageStreamPhase.END, text = "Complete")
    assertTrue(store.recoverStream(complete))
    assertFalse(store.recoverStream(stream(12, 24)))
    store.deleteMessages(12, listOf(23L))
    assertFalse(store.recoverStream(complete.copy(messageId = 23)))
    assertEquals(22, store.unfinishedStreams(12).size)
    assertEquals(23, store.listMessages(12).size)
  }

  @Test
  fun snapshotFillsMissedDeltasWithoutDuplicatingTheLastChunkOrRollingBackNewerText() {
    store.upsertMessage(stream(24, 1))
    val snapshot = stream(24, 1, text = "abc")
    val content = snapshot.content as MessageContent.Stream
    assertTrue(store.recoverStream(snapshot.copy(content = content.copy(delta = "c"))))
    assertFalse(store.recoverStream(stream(24, 1, text = "a")))
    assertFalse(store.recoverStream(stream(24, 1, sequence = 1, text = "stale")))
    assertFalse(store.recoverStream(snapshot.copy(senderId = 2)))
    val stored = store.listMessages(24)
      .single()
    assertEquals("abc", (stored.content as MessageContent.Stream).accumulatedText)
  }

  private fun stream(
    conversation: Long,
    id: Long,
    phase: MessageStreamPhase = MessageStreamPhase.DELTA,
    sequence: Int = 3,
    text: String = "ac"
  ) = MessageData(
    conversationId = conversation.toString(),
    messageId = id,
    senderId = 7,
    content = MessageContent.Stream(phase, sequence, accumulatedText = text),
    replyToMessageId = null,
    replyContext = null,
    createdAt = id,
    edited = false,
    recalled = false
  )
}
