package io.github.kerynex.android.client

import com.api.v1.CompleteUploadRequest
import com.api.v1.PrepareUploadRequest
import java.io.InputStream
import java.io.OutputStream
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.TimeUnit
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.MediaType.Companion.toMediaType
import okio.BufferedSink
import javax.net.ssl.SSLException
import com.api.v1.GetDownloadURLRequest
import io.github.kerynex.android.core.MediaFileData
import com.shared.v1.MediaFileInfo
import com.shared.v1.MediaPurpose
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaApi @Inject constructor(
    private val apiClientFactory: ApiClientFactory,
    private val headers: RpcHeaders
) {
    suspend fun getDownloadUrl(fileId: String): String = downloadTarget(fileId).url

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

    // Keep session headers, cookies and RPC interceptors off the storage connection.
    private val storage = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(5, TimeUnit.MINUTES)
        .build()

    suspend fun downloadFile(fileId: String, size: Long, openOutput: () -> OutputStream) {
        val target = downloadTarget(fileId)
        downloadAttachment(storage, target.url, target.expiresAt, size, openOutput)
    }

    suspend fun directUpload(
        openInput: () -> InputStream,
        fileName: String,
        mime: String,
        size: Long,
        purpose: MediaPurpose
    ): MediaFileData {
        val target = apiClientFactory.createClients().media.prepareUpload(
            request = PrepareUploadRequest.newBuilder()
                .setFileName(fileName).setContentType(mime).setSize(size).setPurpose(purpose)
                .build(),
            headers = headers.current()
        ).requireMessage()
        require(target.sessionId.isNotEmpty() && target.uploadUrl.startsWith("https://"))
        val body = object : RequestBody() {
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = size
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) {
                // Source failures are permanent. Only socket writes can be retried.
                val input = readUploadSource { openInput() }
                input.use {
                    val buffer = ByteArray(32 * 1024)
                    var remaining = size
                    while (remaining > 0) {
                        val n = readUploadSource { input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt()) }
                        if (n <= 0) throw UploadSourceFailure()
                        sink.write(buffer, 0, n)
                        remaining -= n
                    }
                    if (readUploadSource { input.read() } != -1) throw UploadSourceFailure()
                }
            }
        }
        val url = target.uploadUrl.toHttpUrlOrNull()
        require(url != null && url.isHttps && url.username.isEmpty() && url.password.isEmpty())
        // An early HTTP/1.1 rejection may close the socket while the body is still in flight.
        // Never give that socket to the next attempt. HTTP/2 omits this hop-by-hop header.
        val request = Request.Builder().url(url).put(body).header("Connection", "close")
        target.headersMap.forEach { (name, value) ->
            require(name.lowercase() in setOf("content-type", "x-oss-forbid-overwrite", "if-none-match"))
            request.header(name, value)
        }
        if (size >= 10_000_000L) request.header("Expect", "100-continue")
        val put = request.build()
        val createOnly = put.header("If-None-Match") == "*" ||
            put.header("x-oss-forbid-overwrite").equals("true", ignoreCase = true)
        retryStoragePut(target.expiresAt, createOnly) {
            storage.newCall(put).awaitStorageStatus()
        }
        return completeUpload(target.sessionId)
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
        publicUrl = publicUrl
    )

private suspend fun Call.awaitStorageStatus(): Pair<Int, String?> =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                val failure = if (e is SSLException || e is UploadSourceFailure || call.isCanceled()) {
                    IOException("Storage upload failed")
                } else UploadInterrupted()
                continuation.resumeWithException(failure)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = response.use { it.code to it.header("Retry-After") }
                continuation.resume(result)
            }
        })
    }

internal class UploadInterrupted : IOException("Storage connection interrupted")
private class UploadSourceFailure : IOException("Could not read upload source")

private inline fun <T> readUploadSource(read: () -> T): T = try {
    read()
} catch (_: IOException) {
    throw UploadSourceFailure()
} catch (_: RuntimeException) {
    throw UploadSourceFailure()
}

// Replay an ambiguous PUT only under a create-only condition. A conflict is not success.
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
            interruptions++
        }
        check(attempt < 8) { "Storage upload failed ($code)" }
        val now = System.currentTimeMillis()
        val wait = storageBackoff(attempt, hint, now)
        check(wait < deadline - now) { "Storage upload failed ($code): retry window exhausted" }
        delay(wait)
    }
}

private fun storageBackoff(attempt: Int, hint: String?, now: Long): Long {
    val ceiling = 250L shl minOf(attempt, 5)
    val seconds = hint?.trim()?.toLongOrNull()
    val requested = if (seconds != null) {
        seconds.coerceIn(0, 60) * 1000
    } else if (hint != null) {
        runCatching {
            ZonedDateTime.parse(hint, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - now
        }.getOrDefault(0)
    } else 0L
    return maxOf(requested, Random.nextLong(ceiling / 2, ceiling))
}

private class InterruptedDownload(val hint: String? = null) : IOException("Attachment download interrupted")

// Download attempts share the signed URL. The destination must truncate on every open.
internal suspend fun downloadAttachment(
    client: OkHttpClient,
    signedUrl: String,
    expiresAt: Long,
    size: Long,
    openOutput: () -> OutputStream
) {
    require(size in 1..MAX_ATTACHMENT_BYTES)
    val url = signedUrl.toHttpUrlOrNull()
    require(url != null && url.isHttps && url.username.isEmpty() && url.password.isEmpty())
    val request = Request.Builder().url(url).header("Accept-Encoding", "identity").get().build()
    retryDownload(expiresAt) {
        val call = client.newCall(request)
        val finished = kotlinx.coroutines.CompletableDeferred<Unit>()
        try {
            suspendCancellableCoroutine<Unit> { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        finished.complete(Unit)
                        continuation.resumeWithException(InterruptedDownload())
                    }

                    override fun onResponse(call: Call, response: Response) {
                        try {
                            response.use {
                                if (!continuation.isActive) return
                                when (it.code) {
                                    408, 429, 502, 503, 504 -> throw InterruptedDownload(it.header("Retry-After"))
                                    200 -> Unit
                                    else -> throw IOException("Attachment unavailable")
                                }
                                val body = it.body ?: throw IOException("Missing attachment")
                                val length = body.contentLength()
                                if (length >= 0 && length != size) throw IOException("Attachment size mismatch")
                                openOutput().use { output ->
                                    copyAttachment(body.byteStream(), output, size)
                                }
                            }
                            continuation.resume(Unit)
                        } catch (e: Exception) {
                            continuation.resumeWithException(e)
                        } finally {
                            finished.complete(Unit)
                        }
                    }
                })
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            // Wait for the callback to close the provider stream before deleting a partial document.
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { finished.await() }
            throw cancelled
        }
    }
}

internal suspend fun retryDownload(expiresAt: Long, get: suspend () -> Unit) {
    val deadline = minOf(System.currentTimeMillis() + 60_000, expiresAt - 2_000)
    kotlinx.coroutines.withTimeout(300_000L) {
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
                delay(wait)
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
        val count = readAttachment(input, buffer, minOf(buffer.size.toLong(), remaining).toInt())
        if (count <= 0) throw InterruptedDownload()
        output.write(buffer, 0, count)
        remaining -= count
    }
    if (readAttachment(input, buffer, 1) != -1) throw IOException("Oversized attachment")
    output.flush()
}
