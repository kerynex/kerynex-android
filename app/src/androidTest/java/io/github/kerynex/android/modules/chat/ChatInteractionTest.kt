package io.github.kerynex.android.modules.chat

import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kerynex.android.*
import io.github.kerynex.android.R
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.*
import io.github.kerynex.android.local.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ChatInteractionTest {
  @Test
  fun localSearchHidesComposerAndRestoresItsDraft() = onHost {
    openChat()
    fun LauncherActivity.editor(hint: Int) = front.tree()
      .filterIsInstance<EditText>()
      .firstOrNull { it.isShown && getString(hint) == it.hint?.toString() }
    onActivity { host ->
      checkNotNull(host.editor(R.string.chat_placeholder))
        .setText("Draft")
      host.button(R.string.chat_search)
        .performClick()
    }
    awaitView("revealed search field") {
      editor(R.string.chat_search)
        ?.hasFocus() ?: false
    }
    onActivity { host ->
      assertNull(host.editor(R.string.chat_placeholder))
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
      assertNotEquals(host.getString(R.string.loading), results.contentDescription)
      assertTrue(query.text.isEmpty())
      assertTrue(query.hasFocus())
      assertSame(close, host.button(R.string.chat_close_search))
      assertTrue(close.performClick())
    }
    awaitView("composer recovered") {
      null == editor(R.string.chat_search) && "Draft" == editor(R.string.chat_placeholder)?.text
        ?.toString()
    }
    onActivity { host ->
      host.editor(R.string.chat_placeholder)?.text
        ?.clear()
      host.button(R.string.chat_search)
        .performClick()
      host.onBackPressedDispatcher.onBackPressed()
    }
    awaitView("back during reveal") {
      stack.currentActivity is ChatActivity && null != editor(R.string.chat_placeholder) && null == editor(R.string.chat_search)
    }
  }

  private val conversation = "920001000009"
  private val LauncherActivity.history: RecyclerView
    get() = front.tree()
      .filterIsInstance<RecyclerView>()
      .first { (it.layoutManager as? LinearLayoutManager)?.reverseLayout ?: false }

  private fun ActivityScenario<LauncherActivity>.openChat(message: Long = 0) {
    onActivity { it.navigate(Routes.chatRoute(conversation, message)) }
    awaitView("chat") { stack.currentActivity is ChatActivity && front.isLaidOut && front.alpha == 1f }
  }

  @Test
  fun localSearchKeyboardKeepsTheEmptyResultsAndHistoryAnchored() = onHost {
    openChat()
    fun LauncherActivity.results() = front.tree()
      .filterIsInstance<RecyclerListView>()
      .firstOrNull {
        it.isShown && (it.contentDescription
          ?.toString()
          ?.contains(getString(R.string.chat_search_prompt)) ?: false)
      }
    fun View.bottomInWindow(): Int {
      val position = IntArray(2)
      getLocationInWindow(position)
      return position[1] + height
    }
    fun LauncherActivity.ime() = ViewCompat.getRootWindowInsets(front)
      ?.isVisible(WindowInsetsCompat.Type.ime()) ?: false
    onActivity { host ->
      host.button(R.string.chat_search)
        .performClick()
    }
    awaitView("chat search keyboard") {
      ime() && null != results() && front.tree()
        .filterIsInstance<EditText>()
        .any { it.isShown && it.hasFocus() }
    }
    var height = 0
    var timeline = 0
    onActivity { host ->
      val results = checkNotNull(host.results())
      assertEquals(0, results.paddingBottom)
      assertEquals(host.front.bottomInWindow(), results.bottomInWindow())
      height = results.height
      timeline = host.history.bottomInWindow()
      val query = host.front.tree()
        .filterIsInstance<EditText>()
        .single { it.isShown }
      query.setText("Search")
      host.button(R.string.chat_clear_search)
        .performClick()
      assertTrue(query.hasFocus())
    }
    awaitView("empty query keeps keyboard") { ime() && null != results() }
    onActivity { host ->
      androidx.core.view.WindowCompat.getInsetsController(host.window, host.front)
        .hide(WindowInsetsCompat.Type.ime())
    }
    awaitView("chat search keyboard hidden") { !ime() }
    onActivity { host ->
      assertEquals(height, checkNotNull(host.results()).height)
      assertEquals(timeline, host.history.bottomInWindow())
      host.button(R.string.chat_close_search)
        .performClick()
    }
    awaitView("composer after search") {
      front.tree()
        .filterIsInstance<EditText>()
        .any { it.isShown && it.hint == getString(R.string.chat_placeholder) }
    }
    onActivity { host ->
      assertEquals(timeline, host.history.bottomInWindow())
      host.button(R.string.chat_emoji)
        .performClick()
    }
    awaitView("emoji tray resumes after search") { null != front.text("😀") }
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
