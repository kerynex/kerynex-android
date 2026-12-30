package io.github.kerynex.android.modules.miniapp

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QRDecoderTest {
  @Test
  fun cameraReadsPaddedAndRotatedFramesWithoutMovingBuffer() {
    val side = 168
    val value = "kerynex://miniapp/example?startparam=test"
    val code = QRCodeWriter()
      .encode(value, BarcodeFormat.QR_CODE, side, side)
    val decoder = QRDecoder()
    for (step in 1..2) {
      val stride = side * step + 13
      val offset = 7
      val buffer = ByteBuffer.allocateDirect(offset + (side - 1) * stride + (side - 1) * step + 1)
      for (y in 0 until side) {
        for (x in 0 until side) {
          val pixel: Byte = if (code[y, side - x - 1]) 0 else -1
          buffer.put(offset + y * stride + x * step, pixel)
        }
      }
      buffer.position(offset)
      assertEquals(value, decoder.read(buffer, side, side, stride, step))
      assertEquals(offset, buffer.position())
      buffer.limit(buffer.limit() - 1)
      assertNull(decoder.read(buffer, side, side, stride, step))
    }
  }

  @Test
  fun ignoresBlankImageAndReadsGalleryPixels() {
    val side = 128
    val decoder = QRDecoder()
    assertNull(decoder.read(ByteBuffer.allocate(side * side), side, side, side))
    val code = QRCodeWriter()
      .encode("hello", BarcodeFormat.QR_CODE, side, side)
    val pixels = IntArray(side * side) { index -> if (code[index % side, index / side]) -1 else 0xff000000.toInt() }
    assertEquals("hello", decoder.read(pixels, side, side))
  }
}
