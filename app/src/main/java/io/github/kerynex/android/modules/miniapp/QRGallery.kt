package io.github.kerynex.android.modules.miniapp

import android.content.Context
import android.net.Uri
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

internal suspend fun readGalleryCode(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
  val manager = Glide.with(context.applicationContext)
  val target = manager.asBitmap()
    .load(uri)
    .diskCacheStrategy(DiskCacheStrategy.NONE)
    .skipMemoryCache(true)
    .disallowHardwareConfig()
    .fitCenter()
    .submit(1800, 1800)
  try {
    val bitmap = runInterruptible { target.get() }
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    QRDecoder()
      .read(pixels, width, height)
  } finally {
    manager.clear(target)
  }
}
