package io.github.kerynex.android.modules.chat

import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.platform.view.inspector.WindowInspectorCompat
import io.github.kerynex.android.*
import io.github.kerynex.android.R
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.*
import io.github.kerynex.android.local.*
import io.github.kerynex.android.modules.search.SearchActivity
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ChatInteractionTest {
  @Test
  fun liveRemovalTargetsOnlyVisibleBubblesInTheActiveAccountAndConversation() = onHost {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val storage = SecureStorage(context)
    check(!storage.hasTokens())
    val db = LocalDataStore(context)
    val owner = storage.getUserId()
    val id = 920001000011L
    val samples = listOf(
      MessageContent.Text("Sample"), MessageContent.Audio("audio", 1200),
      MessageContent.File("file", "sample.txt", 128), MessageContent.Image("photo", 36, 36)
    )
    val messages = samples.mapIndexed { index, content ->
      MessageData(id.toString(), 101L + index, 7, content, null, null, 1700000000000L + index, false, false)
    }
    val ids = messages.map { it.messageId }
    fun LauncherActivity.visible() = front.tree().filterIsInstance<MessageBubble>()
      .filter { it.remoteId in ids && it.isShown }.toList()
    try {
      db.upsertMessages(messages)
      onActivity { host ->
        host.events.get().removed(owner, id, ids)
        host.navigate(Routes.chatRoute(id.toString()))
      }
      awaitView("four bubbles without replay") { visible().size == ids.size && history.alpha == 1f }
      onActivity { host ->
        host.events.get().removed(owner + 1, id, ids)
        host.events.get().removed(owner, id + 1, ids)
      }
      onActivity { host ->
        assertEquals(ids.size, host.visible().size)
        host.events.get().removed(owner, id, ids.drop(1))
      }
      awaitView("only untouched text remains") { visible().map { it.remoteId } == ids.take(1) }
      onActivity { host -> host.events.get().removed(owner, id, ids) }
      awaitView("all originals hidden") { visible().isEmpty() }
    } finally {
      db.deleteHistory(id, ids.last())
    }
  }

  @Test
  fun threadOpensFromReplyAndReturnsToTheSameConversation() = onHost {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    check(!SecureStorage(context).hasTokens())
    val db = LocalDataStore(context)
    val id = "920001000010"
    fun row(key: Long, label: String, parent: Long? = null) =
      MessageData(id, key, 7, MessageContent.Text(label), parent, null, 1700000000000L + key, false, false,
        threadRootId = parent?.let { 101L })
    try {
      db.upsertMessages(listOf(row(101, "Topic A"), row(102, "First", 101), row(103, "Unrelated"), row(104, "Nested", 102)))
      onActivity { it.navigate(Routes.chatRoute(id)) }
      awaitView("conversation") { front.text("Nested") != null && front.text("Unrelated") != null }
      onActivity { host -> checkNotNull(host.front.text(host.getString(R.string.chat_open_thread))).performClick() }
      awaitView("thread detail") {
        front.text("Topic A") != null && front.text("Nested") != null && front.text("Unrelated") == null
      }
      onActivity { it.onBackPressedDispatcher.onBackPressed() }
      awaitView("timeline restored") { front.text("Nested") != null && front.text("Unrelated") != null }
    } finally {
      db.deleteHistory(id.toLong(), 104)
    }
  }

  private val conversation = "920001000009"
  private val LauncherActivity.history: RecyclerView
    get() = front.tree()
      .filterIsInstance<RecyclerView>()
      .first { (it.layoutManager as? LinearLayoutManager)?.reverseLayout ?: false }

  private fun LauncherActivity.editor(hint: Int) = front.tree()
    .filterIsInstance<EditText>()
    .firstOrNull { it.isShown && getString(hint) == it.hint?.toString() }

  private fun LauncherActivity.searchKeyboardVisible() = ViewCompat.getRootWindowInsets(front)
    ?.isVisible(WindowInsetsCompat.Type.ime()) ?: false

  private fun ActivityScenario<LauncherActivity>.hideSearchKeyboard() {
    onActivity { host ->
      androidx.core.view.WindowCompat.getInsetsController(host.window, host.front)
        .hide(WindowInsetsCompat.Type.ime())
    }
    awaitView("chat search keyboard hidden") { !searchKeyboardVisible() }
  }

  private fun ActivityScenario<LauncherActivity>.openChat(message: Long = 0, conversationId: String = conversation) {
    onActivity { it.navigate(Routes.chatRoute(conversationId, message)) }
    awaitView("chat") { stack.currentActivity is ChatActivity && front.isLaidOut && 1f == front.alpha }
  }

  // PopupMenu is in a separate window, outside the virtual activity's view tree.
  private fun LauncherActivity.chatMenu() = WindowInspectorCompat.getGlobalWindowViews()
    .asSequence()
    .flatMap { it.tree() }
    .filterIsInstance<ListView>()
    .firstOrNull {
      it.isShown && 0 == it.firstVisiblePosition && 2 <= it.childCount &&
        null != it.text(getString(R.string.chat_search)) && null != it.text(getString(R.string.history_clear))
    }

  private fun ActivityScenario<LauncherActivity>.openChatSearch(): ChatActivity {
    lateinit var chat: ChatActivity
    var depth = 0
    onActivity { host ->
      chat = host.stack.currentActivity as ChatActivity
      depth = host.stack.routes.size
      assertFalse(host.front.tree()
        .any { it.isShown && host.getString(R.string.chat_search) == it.contentDescription })
      assertTrue(host.button(R.string.chat_more_actions)
        .performClick())
    }
    awaitView("search and clear history in the chat menu") { null != chatMenu() }
    onActivity { host ->
      val menu = checkNotNull(host.chatMenu())
      val first = menu.getChildAt(0)
      assertNotNull(first.text(host.getString(R.string.chat_search)))
      assertNotNull(menu.getChildAt(1)
        .text(host.getString(R.string.history_clear)))
      assertNotNull(menu.text(host.getString(R.string.flow_organize)))
      assertTrue(menu.performItemClick(first, 0, menu.getItemIdAtPosition(0)))
    }
    awaitView("independent search page with a focused query") {
      val query = editor(R.string.chat_search)
      stack.currentActivity is SearchActivity && depth + 1 == stack.routes.size &&
        front.isLaidOut && 1f == front.alpha && null != query && query.hasFocus()
    }
    onActivity { host ->
      val query = checkNotNull(host.editor(R.string.chat_search))
      assertNull(host.editor(R.string.chat_placeholder))
      assertTrue(query.text.isEmpty())
    }
    return chat
  }

  private fun ActivityScenario<LauncherActivity>.awaitOriginalChat(chat: ChatActivity) {
    awaitView("original chat page after search") {
      stack.currentActivity === chat && front.isLaidOut && 1f == front.alpha &&
        null == editor(R.string.chat_search) && null != editor(R.string.chat_placeholder)
    }
  }

  @Test
  fun localSearchClearsOrClosesAndBothBackActionsRestoreTheSameDraft() = onHost {
    openChat()
    lateinit var draft: EditText
    onActivity { host ->
      draft = checkNotNull(host.editor(R.string.chat_placeholder))
      draft.setText("Draft")
      draft.setSelection(2)
    }
    val chat = openChatSearch()
    onActivity { host ->
      val query = checkNotNull(host.editor(R.string.chat_search))
      val close = host.button(R.string.chat_close_search)
      val results = host.front.tree()
        .filterIsInstance<RecyclerListView>()
        .single { it.isShown }
      query.setText("History")
      assertEquals(host.getString(R.string.loading), results.contentDescription)
      assertFalse(results.isClickable)
      assertSame(close, host.button(R.string.chat_clear_search))
      assertTrue(close.performClick())
      assertTrue(host.stack.currentActivity is SearchActivity)
      assertNotEquals(host.getString(R.string.loading), results.contentDescription)
      assertTrue(query.text.isEmpty())
      assertTrue(query.hasFocus())
      assertSame(close, host.button(R.string.chat_close_search))
      assertTrue(close.performClick())
    }
    fun checkDraft() {
      awaitOriginalChat(chat)
      onActivity { host ->
        assertSame(draft, host.editor(R.string.chat_placeholder))
        assertEquals("Draft", draft.text.toString())
        assertEquals(2, draft.selectionStart)
      }
    }
    checkDraft()
    openChatSearch()
    onActivity { host ->
      checkNotNull(host.editor(R.string.chat_search))
        .setText("Dismiss by back")
    }
    hideSearchKeyboard()
    onActivity { host -> host.onBackPressedDispatcher.onBackPressed() }
    checkDraft()
    openChatSearch()
    onActivity { host ->
      assertTrue(host.button(R.string.back)
        .performClick())
    }
    checkDraft()
    onActivity { draft.text.clear() }
  }

  @Test
  fun localSearchKeyboardKeepsTheEmptyResultsAndHistoryAnchored() = onHost {
    openChat()
    fun LauncherActivity.results(title: Int) = front.tree()
      .filterIsInstance<RecyclerListView>()
      .firstOrNull {
        it.isShown && (it.contentDescription
          ?.toString()
          ?.contains(getString(title)) ?: false)
      }
    fun View.bottomInWindow(): Int {
      val position = IntArray(2)
      getLocationInWindow(position)
      return position[1] + height
    }
    var timeline = 0
    onActivity { host -> timeline = host.history.bottomInWindow() }
    val chat = openChatSearch()
    awaitView("chat search keyboard") { searchKeyboardVisible() && null != results(R.string.chat_search_prompt) }
    var height = 0
    var bottom = 0
    onActivity { host ->
      val results = checkNotNull(host.results(R.string.chat_search_prompt))
      assertEquals(0, results.paddingBottom)
      height = results.height
      bottom = results.bottomInWindow()
      assertEquals(host.front.bottomInWindow(), bottom)
      checkNotNull(host.editor(R.string.chat_search))
        .setText("no-match-920001000009")
    }
    awaitView("no results with keyboard shown") { searchKeyboardVisible() && null != results(R.string.chat_search_empty) }
    fun checkBounds(title: Int) {
      onActivity { host ->
        val results = checkNotNull(host.results(title))
        assertEquals(0, results.paddingBottom)
        assertEquals(height, results.height)
        assertEquals(bottom, results.bottomInWindow())
      }
    }
    checkBounds(R.string.chat_search_empty)
    onActivity { host ->
      host.button(R.string.chat_clear_search)
        .performClick()
    }
    awaitView("empty query keeps keyboard") { searchKeyboardVisible() && null != results(R.string.chat_search_prompt) }
    checkBounds(R.string.chat_search_prompt)
    hideSearchKeyboard()
    checkBounds(R.string.chat_search_prompt)
    onActivity { host ->
      host.button(R.string.chat_close_search)
        .performClick()
    }
    awaitOriginalChat(chat)
    onActivity { host ->
      assertEquals(timeline, host.history.bottomInWindow())
      host.button(R.string.chat_emoji)
        .performClick()
    }
    awaitView("emoji tray resumes after search") { null != front.text("😀") }
  }

  @Test
  fun choosingALocalSearchResultReturnsToTheOriginalChatAtThatMessage() = onHost {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val storage = SecureStorage(context)
    check(!storage.hasTokens())
    val chatId = "920001000115"
    val target = "Saved KerynexMarker result"
    val messages = (1L..90L).map { id ->
      val text = if (12L == id) target else "Search history $id"
      MessageData(chatId, id, 7, MessageContent.Text(text), null, null, 1700000000000L + id * 1000, false, false)
    }
    val positions = ReadingPositions(context, storage)
    val key = runBlocking { positions.key(chatId) }
    val db = LocalDataStore(context)
    try {
      positions.save(key, null)
      db.upsertMessages(messages)
      openChat(conversationId = chatId)
      awaitView("latest history before search") { 1f == history.alpha && null != history.text("Search history 90") }
      onActivity { host -> assertNull(host.history.text(target)) }
      val chat = openChatSearch()
      onActivity { host ->
        assertEquals(Routes.chatSearchRoute(chatId), host.stack.routes.last())
        checkNotNull(host.editor(R.string.chat_search))
          .setText("KerynexMarker")
      }
      awaitView("matching local message") { null != front.text(target) }
      onActivity { host ->
        val label = checkNotNull(host.front.text(target))
        val result = generateSequence<View>(label) { it.parent as? View }
          .first { it.isClickable }
        assertTrue(result.performClick())
      }
      awaitOriginalChat(chat)
      awaitView("selected result visible in the timeline") {
        val hit = history.text(target)
        null != hit && hit.isShown && history.canScrollVertically(1)
      }
    } finally {
      db.deleteMessages(chatId.toLong(), messages.map { it.messageId })
      positions.save(key, null)
      db.close()
    }
  }

  @Test
  fun restoreOffsetAfterReentryAndIncomingMessageAndPreferExplicitTarget() = onHost {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val storage = SecureStorage(context)
    check(!storage.hasTokens())
    val db = LocalDataStore(context)
    val phase = InstrumentationRegistry.getArguments()
      .getString("readingPhase")
    var preserve = false
    val positions = ReadingPositions(context, storage)
    val key = runBlocking { positions.key(conversation) }
    val messages = (1L..121L).map {
      MessageData(conversation, it, 7, MessageContent.Text("history $it"), null, null, 1700000000000L + it * 1000, false, false)
    }
    try {
      var offset = -19
      // A two-run check can stop the process between saving and opening the same Room history.
      if ("restore" != phase) {
        positions.save(key, null)
        db.upsertMessages(messages.take(120))
        openChat()
        awaitView("newest message") { null != history.text("history 120") && 1f == history.alpha }
        onActivity { (it.history.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(31, -19) }
        awaitView("scrolled history") { null != history.text("history 89") }
        SystemClock.sleep(300)
        onActivity {
          val manager = it.history.layoutManager as LinearLayoutManager
          offset = it.history.height - manager.getDecoratedBottom(manager.findViewByPosition(31)!!)
          assertEquals(-19, offset)
          assertTrue("History scroll range", it.history.canScrollVertically(1))
          assertEquals(31, manager.findFirstVisibleItemPosition())
          it.onBackPressedDispatcher.onBackPressed()
        }
        awaitView("parent") { 1 == stack.childCount }
        assertEquals(ReadingPosition(89, offset), runBlocking { positions.read(key) })
        if ("save" == phase) {
          preserve = true
          return@onHost
        }
      } else {
        assertEquals(ReadingPosition(89, offset), runBlocking { positions.read(key) })
      }
      db.upsertMessage(messages.last())
      openChat()
      awaitView("restored row") { 1f == history.alpha && null != history.text("history 89") }
      onActivity {
        val manager = it.history.layoutManager as LinearLayoutManager
        val visible = manager.findViewByPosition(manager.findFirstVisibleItemPosition())!!
        assertNotNull(visible.text("history 89"))
        assertEquals(offset, it.history.height - manager.getDecoratedBottom(visible))
        it.onBackPressedDispatcher.onBackPressed()
      }
      awaitView("parent again") { 1 == stack.childCount }
      openChat(28)
      awaitView("explicit target outside initial page") { null != history.text("history 28") && 1f == history.alpha }
      onActivity { it.button(R.string.chat_scroll_to_latest)
        .performClick() }
      awaitView("return to latest") { !history.canScrollVertically(1) && null != history.text("history 121") }
    } finally {
      if (!preserve) {
        db.deleteMessages(conversation.toLong(), messages.map { it.messageId })
        positions.save(key, null)
      }
      db.close()
    }
  }

  @Test
  fun historyTracksTheComposerThroughKeyboardOpenAndClose() = onHost {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val storage = SecureStorage(context)
    check(!storage.hasTokens())
    val db = LocalDataStore(context)
    val positions = ReadingPositions(context, storage)
    val key = runBlocking { positions.key(conversation) }
    val messages = (1L..44L).map {
      MessageData(conversation, it, 7, MessageContent.Text("keyboard $it"), null, null, 1700000000000L + it * 1000, false, false)
    }
    try {
      positions.save(key, null)
      db.upsertMessages(messages)
      openChat()
      awaitView("latest message") { null != history.text("keyboard 44") && 1f == history.alpha }
      val position = 12
      onActivity { host ->
        val layout = host.history.layoutManager as LinearLayoutManager
        assertFalse(layout.isAutoMeasureEnabled)
        assertTrue(host.history.hasFixedSize())
        layout.scrollToPositionWithOffset(position, -12)
      }
      fun LauncherActivity.bottomOffset(): Int? {
        val layout = history.layoutManager as LinearLayoutManager
        val row = layout.findViewByPosition(position) ?: return null
        return history.height - history.paddingBottom - layout.getDecoratedBottom(row)
      }
      awaitView("reading before IME") { -12 == bottomOffset() }
      // A delayed load status above the list can change its height without moving the composer.
      fun LauncherActivity.historyBottom(): Int {
        val list = history
        val location = IntArray(2)
        list.getLocationOnScreen(location)
        return location[1] + list.height
      }
      var initialBottom = 0
      val frames = mutableListOf<Pair<Int, Int?>>()
      lateinit var observer: ViewTreeObserver.OnPreDrawListener
      onActivity { host ->
        initialBottom = host.historyBottom()
        observer = ViewTreeObserver.OnPreDrawListener {
          frames.add(host.historyBottom() to host.bottomOffset())
          true
        }
        host.front.viewTreeObserver.addOnPreDrawListener(observer)
        val input = host.front.tree().filterIsInstance<EditText>().first { it.isShown }
        input.requestFocus()
        androidx.core.view.WindowCompat.getInsetsController(host.window, input).show(WindowInsetsCompat.Type.ime())
      }
      awaitView("list rising with IME") { historyBottom() < initialBottom - initialBottom / 6 }
      SystemClock.sleep(450L)
      onActivity { host ->
        androidx.core.view.WindowCompat.getInsetsController(host.window, host.front).hide(WindowInsetsCompat.Type.ime())
      }
      awaitView("list returning with IME") { initialBottom == historyBottom() }
      onActivity { host ->
        host.front.viewTreeObserver.removeOnPreDrawListener(observer)
        assertTrue("Bottom offsets during IME motion $frames", frames.isNotEmpty() && frames.all { -12 == it.second })
      }
    } finally {
      db.deleteMessages(conversation.toLong(), messages.map { it.messageId })
      positions.save(key, null)
      db.close()
    }
  }

  @Test
  fun switchesBetweenRealImeAndEmojiAtTheSameHeightAndReplacesSelection() = onHost {
    openChat()
    fun LauncherActivity.input() = front.tree()
      .filterIsInstance<EditText>()
      .first { it.isShown }
    fun LauncherActivity.ime() = ViewCompat.getRootWindowInsets(front)
      ?.isVisible(WindowInsetsCompat.Type.ime()) ?: false
    onActivity {
      val input = it.input()
      input.setText("a中b")
      input.setSelection(1, 2)
      input.requestFocus()
      androidx.core.view.WindowCompat.getInsetsController(it.window, input)
        .show(WindowInsetsCompat.Type.ime())
    }
    awaitView("system keyboard") { ime() }
    SystemClock.sleep(550)
    var y = 0
    val frames = mutableListOf<Int>()
    lateinit var listener: ViewTreeObserver.OnPreDrawListener
    fun LauncherActivity.top() = IntArray(2)
      .also { input()
        .getLocationOnScreen(it) }[1]
    onActivity { host ->
      y = host.top()
      listener = ViewTreeObserver.OnPreDrawListener {
        frames.add(host.top())
        true
      }
      host.front.viewTreeObserver.addOnPreDrawListener(listener)
      host.button(R.string.chat_emoji)
        .performClick()
    }
    awaitView("emoji panel") { !ime() && null != front.text("😀") }
    SystemClock.sleep(450)
    onActivity {
      assertEquals(y, it.top())
      val emoji = it.front.tree()
        .filterIsInstance<TextView>()
        .last { view -> "😀" == view.text.toString() }
      emoji.performClick()
      assertEquals("a😀b", it.input().text
        .toString())
      it.button(R.string.rec_keyboard)
        .performClick()
    }
    awaitView("keyboard after panel") { ime() }
    SystemClock.sleep(450)
    onActivity {
      it.front.viewTreeObserver.removeOnPreDrawListener(listener)
      assertEquals(y, it.top())
      assertTrue("No intermediate input bar movement: $frames", frames.isNotEmpty() && frames.all { position -> position == y })
      it.input().text
        .clear()
    }
  }
}
