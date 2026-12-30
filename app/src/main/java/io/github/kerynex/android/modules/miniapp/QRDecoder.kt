package io.github.kerynex.android.modules.miniapp

import com.google.zxing.BinaryBitmap
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer

internal class QRDecoder {
  private val reader = QRCodeReader()
  private var luminance = ByteArray(0)

  // CameraX can pad each row and omit padding after the last pixel.
  fun read(source: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int = 1): String? {
    if (0 >= width || 0 >= height || 0 >= pixelStride || 0 >= rowStride) {
      return null
    }
    val bytesPerRow = (width - 1L) * pixelStride + 1
    if (bytesPerRow > rowStride || (height - 1L) * rowStride + bytesPerRow > source.remaining()) {
      return null
    }
    val buffer = source.duplicate()
    val start = buffer.position()
    if (luminance.size < width * height) {
      luminance = ByteArray(width * height)
    }
    if (1 == pixelStride && width == rowStride) {
      buffer.get(luminance, 0, width * height)
    } else {
      for (y in 0 until height) {
        val row = start + y * rowStride
        if (1 == pixelStride) {
          buffer.position(row)
          buffer.get(luminance, y * width, width)
        } else {
          for (x in 0 until width) {
            luminance[y * width + x] = buffer.get(row + x * pixelStride)
          }
        }
      }
    }
    val plane = PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
    return decode(plane)
  }

  fun read(pixels: IntArray, width: Int, height: Int): String? {
    val plane = RGBLuminanceSource(width, height, pixels)
    return decode(plane) ?: decode(plane.invert())
  }

  private fun decode(source: LuminanceSource): String? {
    return try {
      reader.decode(BinaryBitmap(HybridBinarizer(source))).text
    } catch (x: Throwable) {
      if (x !is ReaderException) {
        throw x
      }
      null
    } finally {
      reader.reset()
    }
  }
}
