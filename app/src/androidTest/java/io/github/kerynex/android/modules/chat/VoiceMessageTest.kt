package io.github.kerynex.android.modules.chat

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.SeekBar
import io.github.kerynex.android.R
import io.github.kerynex.android.core.MessageContent
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.onHost
import io.github.kerynex.android.onMain
import io.github.kerynex.android.text
import io.github.kerynex.android.tree
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceMessageTest {
  @Test
  fun playbackAndRetryKeepTheSameBubbleSize() = onMain { context ->
    val bubble = VoiceMessageView(context)
    val transcript = "Transcript"
    bubble.bind(12400, transcript, {}, {}, {}, {})
    val timeline = bubble.tree()
      .filterIsInstance<SeekBar>()
      .single()
    fun measure(): Pair<Int, Int> {
      bubble.measure(View.MeasureSpec.makeMeasureSpec(260.dpi, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED)
      bubble.layout(0, 0, bubble.measuredWidth, bubble.measuredHeight)
      return bubble.width to bubble.height
    }
    val size = measure()
    assertNotNull(bubble.text(context.getString(R.string.voice_seconds, 13)))
    assertEquals(View.INVISIBLE, timeline.visibility)
    bubble.loading()
    assertEquals(size, measure())
    bubble.playing(2200, 12400)
    assertEquals(size, measure())
    assertNotNull(bubble.text(context.getString(R.string.voice_seconds, 2)))
    assertEquals(View.VISIBLE, timeline.visibility)
    assertEquals(2200, timeline.progress)
    assertEquals(12400, timeline.max)
    bubble.reset(failed = true)
    assertEquals(size, measure())
    assertEquals(View.INVISIBLE, timeline.visibility)
    assertNotNull(bubble.text(context.getString(R.string.retry)))
    assertNotNull(bubble.text(transcript))
  }

  @Test
  fun switchingMessagesAndDetachingCancelPendingAudio() = onHost {
    onActivity { host ->
      val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
      val requests = mutableListOf<String>()
      val cancelled = mutableListOf<String>()
      val playback = VoicePlayback(scope, { id ->
        requests.add(id)
        try {
          awaitCancellation()
        } finally {
          cancelled.add(id)
        }
      }) { true }
      val decor = host.window.decorView as ViewGroup
      val parent = FrameLayout(host)
      decor.addView(parent)
      try {
        fun bubble(id: String): VoiceMessageView {
          val view = VoiceMessageView(host)
          parent.addView(view)
          playback.bind(view, MessageContent.Audio(id, 4200))
          return view
        }
        val first = bubble("a")
        val second = bubble("b")
        assertTrue(first.performClick())
        assertTrue(second.performClick())
        assertEquals(listOf("a", "b"), requests)
        assertEquals(listOf("a"), cancelled)
        parent.removeView(first)
        assertEquals(listOf("a"), cancelled)
        parent.removeView(second)
        assertEquals(requests, cancelled)
      } finally {
        decor.removeView(parent)
        scope.cancel()
      }
    }
  }
}
