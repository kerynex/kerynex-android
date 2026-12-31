package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.core.MessageData
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRenderFlowsTest {
  private fun <T> CoroutineScope.capture(flow: Flow<T>): List<T> {
    val values = mutableListOf<T>()
    launch(Dispatchers.Unconfined) { flow.collect { values.add(it) } }
    return values
  }

  @Test
  fun changesReachOnlyTheAffectedControls() = runBlocking {
    val state = MutableStateFlow(ChatUiState(conversationPeerId = 7))
    val render = ChatRenderFlows(state)
    val headers = capture(render.header)
    val tools = capture(render.tools)
    val suggestions = capture(render.suggestions)
    val statuses = capture(render.status)
    val history = capture(render.history)
    state.value = state.value.copy(conversationTitle = "Peer")
    state.value = state.value.copy(agentToolsLoadFailed = true)
    state.value = state.value.copy(isLoadingMentions = true)
    state.value = state.value.copy(error = "offline")
    state.value = state.value.copy(error = "retry", isLoadingMore = true)
    state.value = state.value.copy(isLoadingMentions = false, mentionsLoadFailed = true)
    coroutineContext.cancelChildren()
    assertEquals(listOf("", "Peer"), headers.map { it.title })
    assertEquals(listOf(false, true), tools)
    assertEquals(listOf(false, true), suggestions.map { it.mentionsLoadFailed })
    assertEquals(listOf(ChatStatus.NONE, ChatStatus.EMPTY_ERROR), statuses)
    assertEquals(1, history.size)
  }

  @Test
  fun aGroupNeverBorrowsTheNameOfAMemberWithTheSameNumericId() {
    val state = ChatUiState(
      conversationPeerId = 7,
      isGroupConversation = true,
      senderNames = mapOf(7 to "Member"),
      senderAvatarURLs = mapOf(7 to "member")
    )
    assertEquals(ChatHeader(7, "", null, null), state.header)
    assertEquals(ChatHeader(7, "", "Member", "member"), state.copy(isGroupConversation = false).header)
  }

  @Test
  fun aLookupWaitsForItsExactRowAndTimesOutIfTheRowWasDeleted() = runBlocking {
    val row = ChatMessageItem.Remote(MessageData("8", 12, 7, MessageContent.Text("target"), null, null, 1, false, false))
    val state = MutableStateFlow(ChatUiState(isLocatingMessage = true))
    val pending = async(start = CoroutineStart.UNDISPATCHED) {
      state.awaitScrollTarget(12L, 12L, restoring = false)
    }
    assertFalse(pending.isCompleted)
    state.value = state.value.copy(messages = listOf(row))
    assertEquals(12L, pending.await())
    state.value = state.value.copy(messages = emptyList())
    assertNull(state.awaitScrollTarget(12L, 12L, restoring = false, timeout = 10.milliseconds))
    assertNull(state.awaitScrollTarget(12L, null, restoring = true))
  }

  @Test
  fun onlySilentReadingPositionRestorationMayUseANeighbor() = runBlocking {
    val neighbor = ChatMessageItem.Remote(MessageData("8", 11, 7, MessageContent.Text("nearby"), null, null, 1, false, false))
    val state = MutableStateFlow(ChatUiState(messages = listOf(neighbor)))
    assertNull(state.awaitScrollTarget(12L, 11L, restoring = false))
    assertEquals(11L, state.awaitScrollTarget(12L, 11L, restoring = true))
  }

  @Test
  fun targetStaysWithTheRowsUntilAcknowledged() = runBlocking {
    val state = MutableStateFlow(ChatUiState(isGroupConversation = true))
    val render = ChatRenderFlows(state)
    val history = capture(render.history)
    val target = ChatMessageItem.Remote(MessageData("8", 12, 7, MessageContent.Text("target"), null, null, 1, false, false))
    state.value = state.value.copy(isLocatingMessage = true)
    state.value = state.value.copy(isLocatingMessage = false, scrollToMessageId = 12)
    state.value = state.value.copy(isLoading = false, messages = listOf(target))
    state.value = state.value.copy(mentionsLoadFailed = true, isRefreshing = true)
    state.value = state.value.copy(senderNames = mapOf(7 to "Peer"))
    state.value = state.value.copy(uploadSources = mapOf(17L to "preview"))
    state.value = state.value.copy(scrollToMessageId = null)
    coroutineContext.cancelChildren()
    assertTrue(history[1].isLocatingMessage)
    assertEquals(listOf(null, null, 12L, 12L, 12L, 12L, null), history.map { it.scrollToMessageId })
    assertTrue(history[2].messages.isEmpty())
    assertEquals(listOf(target), history[3].messages)
  }
}
