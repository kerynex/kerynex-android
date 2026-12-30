package io.github.kerynex.android.client

import android.content.Context
import com.api.v1.CompleteUploadRequest
import com.api.v1.GetDownloadURLRequest
import com.api.v1.PrepareUploadRequest
import com.shared.v1.MediaFileInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.kerynex.android.core.CoreException
import io.github.kerynex.android.core.MediaFileData
import io.github.kerynex.android.core.MediaPurpose
import io.github.kerynex.android.core.requestNative
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Singleton
class MediaApi @Inject constructor(
  private val secure: io.github.kerynex.android.core.SecureStorage,
  @ApplicationContext private val context: Context,
  private val apiClientFactory: ApiClientFactory,
  private val headers: RpcHeaders
) {
  suspend fun getDownloadURL(fileId: String): String = downloadTarget(fileId).url

  private suspend fun downloadTarget(fileId: String): com.api.v1.GetDownloadURLResponse {
    return apiClientFactory.createClients()
      .media
      .getDownloadURL(
        request = GetDownloadURLRequest.newBuilder()
          .setFileId(fileId)
          .build(),
        headers = headers.current()
      )
      .requireMessage()
  }

  suspend fun downloadFile(fileId: String, size: Long, openOutput: () -> OutputStream) {
    require(size in 1..MAX_ATTACHMENT_BYTES)
    deliverAttachment(cachedFile(fileId, size), size, openOutput)
  }

  private fun identity(id: String) = "${apiClientFactory.currentConfig().apiBaseURL}:${secure.getUserId()}:$id"

  suspend fun cachedFile(fileId: String, size: Long = 0): File = withContext(Dispatchers.IO) {
    val key = identity(fileId)
    val login = secure.notificationSession()
    check(login.isNotBlank())
    val result = io.github.kerynex.android.core.MediaCache.resolve(context, key, size) { file ->
      check(login == secure.notificationSession())
      val target = downloadTarget(fileId)
      retryDownload(target.expiresAt) {
        val (status, hint) = transfer(target.url, size, file, null)
        if (status in setOf(0, 408, 429, 500, 502, 503, 504)) {
          throw InterruptedDownload(hint)
        }
        check(status in 200..299)
      }
      check(login == secure.notificationSession())
    }
    check(login == secure.notificationSession())
    result
  }

  private suspend fun temporary(block: suspend (File) -> Unit) = withContext(Dispatchers.IO) {
    val file = File.createTempFile("transfer-", null, context.cacheDir)
    try {
      block(file)
    } finally {
      file.delete()
    }
  }

  private suspend fun transfer(url: String, size: Long, file: File, headers: Map<String, String>?): Pair<Int, String?> {
    val request = JSONObject()
      .put("op", "transfer")
      .put("url", url)
      .put("file", file.path)
      .put("size", size.takeIf { 0 < it })
      .put("put", null != headers)
    if (null != headers) {
      request.put("headers", JSONObject(headers))
    }
    val result = try {
      requestNative(request)
    } catch (x: Throwable) {
      if (x !is CoreException) {
        throw x
      }
      return 0 to null
    }
    return result.getInt("status") to result.optString("retry")
      .takeUnless { result.isNull("retry") }
  }

  suspend fun directUpload(
    openInput: () -> InputStream,
    fileName: String,
    mime: String,
    size: Long,
    purpose: MediaPurpose
  ): MediaFileData {
    val target = apiClientFactory.createClients().media
      .prepareUpload(
        request = PrepareUploadRequest.newBuilder()
          .setFileName(fileName)
          .setContentType(mime)
          .setSize(size)
          .setPurposeValue(purpose.number)
          .build(),
        headers = headers.current()
      )
      .requireMessage()
    require(target.sessionId.isNotEmpty() && target.uploadUrl.startsWith("https://"))
    val headers = target.headersMap.toMutableMap()
    if (headers.keys.none { it.equals("Content-Type", true) }) {
      headers["Content-Type"] = mime
    }
    val createOnly = headers.any { (key, value) ->
      (key.equals("If-None-Match", true) && "*" == value) ||
        (key.equals("x-oss-forbid-overwrite", true) && value.equals("true", true))
    }
    val owner = secure.notificationSession()
    lateinit var completed: MediaFileData
    temporary { file ->
      openInput()
        .use { input ->
          file.outputStream()
            .use { copyAttachment(input, it, size) }
        }
      retryStoragePut(target.expiresAt, createOnly) {
        transfer(target.uploadUrl, size, file, headers)
      }
      completed = completeUpload(target.sessionId)
      if (owner == secure.notificationSession()) {
        runCatching {
          io.github.kerynex.android.core.MediaCache.resolve(context, identity(completed.fileId), size) {
            file.copyTo(it, overwrite = true)
          }
        }
      }
    }
    return completed
  }

  suspend fun completeUpload(sessionId: String): MediaFileData {
    return apiClientFactory.createClients()
      .media
      .completeUpload(
        request = CompleteUploadRequest.newBuilder()
          .setSessionId(sessionId)
          .build(),
        headers = headers.current()
      )
      .requireMessage()
      .file
      .toData()
  }
}

private fun MediaFileInfo.toData(): MediaFileData =
  MediaFileData(
    fileId = fileId,
    fileName = fileName,
    contentType = contentType,
    size = size,
    width = width,
    height = height,
    durationMs = durationMs,
    thumbnailFileId = thumbnailFileId,
    publicURL = publicUrl
  )

internal suspend fun deliverAttachment(file: File, size: Long, openOutput: () -> OutputStream) = withContext(Dispatchers.IO) {
  file.inputStream()
    .use { input -> openOutput()
      .use { copyAttachment(input, it, size) } }
}

internal class UploadInterrupted : IOException("Storage connection interrupted")

internal suspend fun retryStoragePut(
  expiresAt: Long,
  createOnly: Boolean,
  put: suspend () -> Pair<Int, String?>
) {
  val deadline = minOf(System.currentTimeMillis() + 60_000, expiresAt - 2_000)
  var interruptions = 0
  for (attempt in 0..8) {
    check(attempt == 0 || System.currentTimeMillis() < deadline) { "Storage retry window expired" }
    val (code, hint) = try {
      put()
    } catch (e: UploadInterrupted) {
      if (!createOnly || interruptions >= 3 || attempt == 8) throw e
      0 to null
    }
    if (code in 200..299) return
    if (code != 429) {
      check(createOnly && code in setOf(0, 408, 502, 503, 504) && interruptions < 3) {
        "Storage upload failed ($code)"
      }
      ++interruptions
    }
    check(attempt < 8) { "Storage upload failed ($code)" }
    val now = System.currentTimeMillis()
    val wait = storageBackoff(attempt, hint, now)
    check(wait < deadline - now) { "Storage upload failed ($code): retry window exhausted" }
    delay(wait.milliseconds)
  }
}

private fun storageBackoff(attempt: Int, hint: String?, now: Long): Long {
  val ceiling = 250L shl minOf(attempt, 5)
  val seconds = hint?.trim()
    ?.toLongOrNull()
  val requested = if (seconds != null) {
    seconds.coerceIn(0, 60) * 1000
  } else if (hint != null) {
    runCatching {
      ZonedDateTime.parse(hint, DateTimeFormatter.RFC_1123_DATE_TIME)
        .toInstant()
        .toEpochMilli() - now
    }
      .getOrDefault(0)
  } else 0L
  return maxOf(requested, Random.nextLong(ceiling / 2, ceiling))
}

private class InterruptedDownload(val hint: String? = null) : IOException("Attachment download interrupted")

// Download attempts share the signed URL. The destination must truncate on every open.
internal suspend fun retryDownload(expiresAt: Long, get: suspend () -> Unit) {
  val deadline = minOf(System.currentTimeMillis() + 60_000, expiresAt - 2_000)
  kotlinx.coroutines.withTimeout(300_000.milliseconds) {
    for (attempt in 0..3) {
      if (attempt > 0 && System.currentTimeMillis() >= deadline) throw InterruptedDownload()
      try {
        get()
        return@withTimeout
      } catch (e: InterruptedDownload) {
        if (attempt == 3) throw e
        val now = System.currentTimeMillis()
        val wait = storageBackoff(attempt, e.hint, now)
        if (wait >= deadline - now) throw e
        delay(wait.milliseconds)
      }
    }
  }
}

private fun readAttachment(input: InputStream, buffer: ByteArray, length: Int): Int =
  try {
    input.read(buffer, 0, length)
  } catch (_: IOException) {
    throw InterruptedDownload()
  }

private const val MAX_ATTACHMENT_BYTES = 100L * 1024 * 1024

internal fun copyAttachment(input: InputStream, output: OutputStream, size: Long) {
  require(size in 1..MAX_ATTACHMENT_BYTES)
  val buffer = ByteArray(32 * 1024)
  var remaining = size
  while (remaining > 0) {
    val count = readAttachment(input, buffer, minOf(buffer.size.toLong(), remaining)
      .toInt())
    if (count <= 0) throw InterruptedDownload()
    output.write(buffer, 0, count)
    remaining -= count
  }
  if (readAttachment(input, buffer, 1) != -1) throw IOException("Oversized attachment")
  output.flush()
}
