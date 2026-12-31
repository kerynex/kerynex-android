package io.github.kerynex.android.base

import android.view.View
import io.github.kerynex.android.ktv.widget.ActivityLayout
import io.github.kerynex.android.onHost
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import org.junit.Assert.assertEquals
import org.junit.Test

class VisibleWatchTest {
  @Test
  fun resumingReadsTheLatestStateAndDeliversQueuedEventsOnlyOnce() = onHost {
    onActivity { host ->
      val state = MutableStateFlow(0)
      val events = Channel<Int>(Channel.BUFFERED)
      val rendered = mutableListOf<Int>()
      val delivered = mutableListOf<Int>()
      val page = object : BaseActivity(Routes.MAIN) {
        override fun onCreateView(): View {
          watch(state) { rendered.add(it) }
          watch(events.receiveAsFlow()) { delivered.add(it) }
          return View(context)
        }
      }
      val stack = ActivityLayout(host)
      stack.bind(page, emptyList())
      try {
        stack.start()
        state.value = 1
        events.trySend(1)
        stack.stop()
        state.value = 2
        state.value = 3
        events.trySend(2)
        assertEquals(listOf(0, 1), rendered)
        assertEquals(listOf(1), delivered)
        stack.start()
        stack.stop()
        stack.start()
      } finally {
        stack.close()
      }
      state.value = 4
      events.trySend(3)
      assertEquals(listOf(0, 1, 3, 3), rendered)
      assertEquals(listOf(1, 2), delivered)
      events.close()
    }
  }
}
