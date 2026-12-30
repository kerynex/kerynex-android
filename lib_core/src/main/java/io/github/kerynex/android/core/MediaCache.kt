package io.github.kerynex.android.core

import android.content.Context
import com.bumptech.glide.Glide
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class CacheKind { PHOTOS, VIDEOS, AUDIO, FILES }

object MediaCache {
  suspend fun summary(context: Context, clear: Set<CacheKind> = emptySet()): Map<CacheKind, Long> = withContext(Dispatchers.IO) {
    val root = File(context.cacheDir, "kerynex/media")
    val request = JSONObject()
      .put("op", "manage_cache")
      .put("root", root.path)
      .put("clear", JSONObject(clear.associate { it.name.lowercase() to true }))
    val sizes = callNative(request)
    if (clear.isNotEmpty()) {
      withContext(Dispatchers.Main.immediate) {
        Glide.get(context)
          .clearMemory()
      }
    }
    CacheKind.entries.associateWith { sizes.optLong(it.name.lowercase()) }
  }

  private val locks = Array(64) { Mutex() }

  internal suspend fun resolve(context: Context, identity: String, size: Long, fetch: suspend (File) -> Unit): File =
    withContext(Dispatchers.IO) {
      val root = File(context.cacheDir, "kerynex/media")
      val digest = MessageDigest.getInstance("SHA-256")
        .digest(identity.toByteArray())
      val key = digest.joinToString("") { "%02x".format(it) }
      val request = JSONObject()
        .put("op", "cache")
        .put("root", root.path)
        .put("key", key)
        .put("size", size)
      locks[digest.first()
        .toInt() and 63].withLock {
        val cached = callNative(request)
        if (cached.has("file")) {
          return@withLock File(cached.getString("file"))
        }
        val temporary = File.createTempFile("media-", ".part", root)
        try {
          fetch(temporary)
          ensureActive()
          File(callNative(request.put("publish", temporary.path))
            .getString("file"))
        } finally {
          temporary.delete()
        }
      }
    }

  suspend fun cachedPublic(context: Context, url: String): File? = withContext(Dispatchers.IO) {
    val root = File(context.cacheDir, "kerynex/media")
    val digest = MessageDigest.getInstance("SHA-256")
      .digest("public:$url".toByteArray())
    File(root, digest.joinToString("") { "%02x".format(it) })
      .takeIf { it.isFile }
  }

  suspend fun remote(context: Context, url: String): File =
    resolve(context, "public:$url", 0) { target ->
      val request = JSONObject()
        .put("op", "transfer")
        .put("url", url)
        .put("file", target.path)
        .put("public", true)
      check(requestNative(request)
        .getInt("status") in 200..299)
    }
}
