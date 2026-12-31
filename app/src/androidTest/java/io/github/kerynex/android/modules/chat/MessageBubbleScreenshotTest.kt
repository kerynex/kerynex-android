package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.ktv.dpi
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.format.DateFormat
import io.github.kerynex.android.modules.theme.colors
import java.util.Date
import android.view.View
import io.github.kerynex.android.*
import io.github.kerynex.android.core.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class MessageBubbleScreenshotTest {
  @Test
  fun movingTheTimePreservesTheBubblePixelsAndTailDirection() = onHost {
    onActivity { host ->
      val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
      val presenter = host.providers.chat.create("920001000009")
      val reactions = host.providers.reactions.get()
      val media = MediaViewer {}
      try {
        val voice = VoicePlayback(scope, presenter::localMedia) { true }
        val renderer = MessageBubbles(host, scope, presenter, reactions, media, voice, {}, {}, { _, _ -> })
        val message = MessageData("920001000009", 42, 7, MessageContent.Text(SampleText), null, null, 1700000000000, false, false)
        val row = ChatTimelineItem.Message(ChatMessageItem.Remote(message), true)
        val width = 360.dpi
        val stamp = DateFormat.getTimeFormat(host)
          .format(Date(message.createdAt))
        for (own in listOf(false, true)) {
          val state = ChatUiState(currentUserId = if (own) 7 else 1)
          fun render(time: Boolean): Pair<Bitmap, MessageBubble> {
            val view = renderer.create(row.copy(showTime = time), state)
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
            view.layout(0, 0, width, view.measuredHeight)
            val bitmap = Bitmap.createBitmap(width, view.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(host.colors.surfaceVariant)
            view.draw(canvas)
            val bubble = view.tree()
              .filterIsInstance<MessageBubble>()
              .single()
            assertNotNull(bubble.text(SampleText))
            assertNull(bubble.text(stamp))
            if (time) {
              val clock = checkNotNull(view.text(stamp))
              assertEquals(bubble.bottom + 4.dpi, clock.top)
            } else {
              assertNull(view.text(stamp))
            }
            return bitmap to bubble
          }
          val (stamped, bubble) = render(true)
          val (compact, _) = render(false)
          assertTrue(stamped.height > compact.height)
          val cropped = Bitmap.createBitmap(stamped, 0, 0, width, compact.height)
          assertTrue(cropped.sameAs(compact))
          val right = own == (View.LAYOUT_DIRECTION_LTR == bubble.layoutDirection)
          val near = if (right) bubble.right - 3.dpi else bubble.left + 3.dpi
          val far = if (right) bubble.left + 3.dpi else bubble.right - 3.dpi
          val y = bubble.bottom - 3.dpi
          assertEquals(12.dpi, if (right) width - bubble.right else bubble.left)
          assertEquals(if (own) host.colors.primaryContainer else host.colors.surface, stamped.getPixel(near, y))
          assertEquals(host.colors.surfaceVariant, stamped.getPixel(far, y))
          assertEquals(host.colors.surfaceVariant, stamped.getPixel(near, bubble.top + 3.dpi))
        }
      } finally {
        scope.cancel()
        presenter.close()
        reactions.close()
      }
    }
  }

  private companion object {
    const val SampleText = "Reliable messages survive restarts."
  }
}
