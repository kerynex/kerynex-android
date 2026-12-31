package io.github.kerynex.android.widgets

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.view.Choreographer
import android.widget.TextView
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.WeakHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object EmojiImages {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val worker = Dispatchers.IO.limitedParallelism(1)
  private val cache = LruCache<Int, Bitmap>(384)
  private val waiting = mutableMapOf<Int, WeakHashMap<TextView, Unit>>()
  private val failed = mutableSetOf<Int>()
  private val redraw = WeakHashMap<TextView, Unit>()
  private var scheduled = false
  private var loading: Deferred<EmojiCatalog>? = null
  private var pack: ByteBuffer? = null
  var catalog: EmojiCatalog? = null
    private set

  fun load(context: Context): Deferred<EmojiCatalog> {
    loading?.takeUnless { it.isCancelled }
      ?.let { return it }
    val assets = context.applicationContext.assets
    val task = scope.async {
      val loaded = withContext(worker) {
        assets.open("emoji/index.tsv")
          .bufferedReader()
          .use { EmojiCatalog(it) }
      }
      catalog = loaded
      loaded
    }
    loading = task
    return task
  }

  fun bitmap(owner: TextView, image: EmojiImage): Bitmap? {
    val key = image.offset
    cache.get(key)
      ?.let { return it }
    if (key in failed) {
      return null
    }
    val observers = waiting[key]
    if (null != observers) {
      observers[owner] = Unit
      return null
    }
    waiting[key] = WeakHashMap<TextView, Unit>()
      .apply { this[owner] = Unit }
    val assets = owner.context.applicationContext.assets
    scope.launch {
      val bitmap = withContext(worker) { decode(assets, image) }
      if (null == bitmap) {
        failed.add(key)
      } else {
        cache.put(key, bitmap)
      }
      waiting.remove(key)
        ?.let { redraw.putAll(it) }
      scheduleRedraw()
    }
    return null
  }

  fun unavailable(image: EmojiImage) = image.offset in failed

  private fun scheduleRedraw() {
    if (scheduled || redraw.isEmpty()) {
      return
    }
    scheduled = true
    Choreographer.getInstance()
      .postFrameCallback {
        scheduled = false
        val owners = redraw.keys.toList()
        redraw.clear()
        owners.forEach { it.redrawEmoji() }
      }
  }

  // The uncompressed APK asset is mapped once. Only the selected PNG is copied and decoded.
  private fun open(assets: AssetManager): ByteBuffer {
    return assets.openFd("emoji/emoji.pack")
      .use { asset ->
        FileInputStream(asset.fileDescriptor)
          .use { stream ->
            stream.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length)
          }
      }
  }

  private fun decode(assets: AssetManager, image: EmojiImage): Bitmap? {
    return try {
      val data = pack ?: open(assets)
        .also { pack = it }
      val bytes = ByteArray(image.size)
      data.position(image.offset)
      data.get(bytes)
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (x: Throwable) {
      if (x !is java.io.IOException && x !is RuntimeException) {
        throw x
      }
      null
    }
  }
}
