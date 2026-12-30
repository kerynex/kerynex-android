package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.ktv.dpi
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import io.github.kerynex.android.*
import io.github.kerynex.android.core.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class MessageBubbleScreenshotTest {
  @Test
  fun textMessageMatchesVisualBaseline() = onHost {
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
        val view = renderer.create(row, ChatUiState(currentUserId = 1))
        val width = 360.dpi
        val height = 120.dpi
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        view.draw(canvas)
        assertNotNull(view.text(SampleText))
        val hash = differenceHash(bitmap)
        val expected = if (host.resources.displayMetrics.densityDpi == 420) Pixel7Hash else ExpectedPerceptualHash
        val distance = hammingDistance(expected, hash)
        assertTrue("Visual distance $distance, actual=$hash", distance <= MaxHammingDistance)
      } finally {
        scope.cancel()
        presenter.close()
        reactions.close()
      }
    }
  }

  private fun differenceHash(source: Bitmap): String {
    val scaled = Bitmap.createScaledBitmap(source, 33, 16, true)
    val bits = buildString(512) {
      for (y in 0 until 16) {
        for (x in 0 until 32) {
          append(if (luminance(scaled.getPixel(x, y)) > luminance(scaled.getPixel(x + 1, y))) '1' else '0')
        }
      }
    }
    return bits.chunked(4)
      .joinToString("") { nibble ->
        nibble.toInt(radix = 2)
          .toString(radix = 16)
      }
  }

  private fun luminance(color: Int): Int =
    (android.graphics.Color.red(color) * 299 +
      android.graphics.Color.green(color) * 587 +
      android.graphics.Color.blue(color) * 114) / 1000

  private fun hammingDistance(expected: String, actual: String): Int {
    assertEquals("Perceptual hash length", expected.length, actual.length)
    return expected.zip(actual)
      .sumOf { (expectedNibble, actualNibble) ->
        Integer.bitCount(expectedNibble.digitToInt(16) xor actualNibble.digitToInt(16))
      }
  }

  private companion object {
    const val SampleText = "Reliable messages survive restarts."
    const val MaxHammingDistance = 8
    // Reviewed API 36 Pixel 7 rendering at 420 dpi.
    const val Pixel7Hash =
      "00000000000000000000000050000000695592000000000000000200000000000000000000000000000000000000000000000000000000000000000000000000"
    // View rendering on the API 36 test device, with the existing eight-bit tolerance.
    const val ExpectedPerceptualHash =
      "00000000000000000000000054988b00556215000000000000000100000000000000000000000000000000000000000000000000000000000000000000000000"
  }
}
