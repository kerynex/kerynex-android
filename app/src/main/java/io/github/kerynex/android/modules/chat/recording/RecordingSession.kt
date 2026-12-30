package io.github.kerynex.android.modules.chat.recording

import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.modules.chat.VoiceRecorder
import java.io.File
import java.util.UUID
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class RecordingDraft(
  val file: File,
  val video: Boolean,
  val durationMs: Int,
  val owner: String
) {
  fun discard() {
    val output = file
    Dispatchers.IO.dispatch(EmptyCoroutineContext) { output.delete() }
  }
}

// Ownership transfers to the composer only after the encoder has closed and the output has been validated.
internal class RecordingSession(
  host: LauncherActivity,
  val video: Boolean,
  private val onLimit: () -> Unit,
  private val onError: () -> Unit
) {
  private val storage = host.storage
  private val main = Handler(Looper.getMainLooper())
  private val directory = File(host.cacheDir, "camera")
  private val extension = if (video) "mp4" else "m4a"
  private val output = File(directory, "recording-${UUID.randomUUID()}.$extension")
  private val voice = if (video) null else VoiceRecorder(host.applicationContext)
  val camera = if (video) RoundVideoRecorder(host, output, onLimit, onError) else null
  private var owner = ""
  private var delivered = false
  private var closed = false

  suspend fun start(): Boolean {
    owner = withContext(Dispatchers.IO) {
      if (!directory.isDirectory) {
        directory.mkdirs()
        check(directory.isDirectory)
      }
      storage.notificationSession()
    }
    if (closed || owner.isBlank()) {
      return false
    }
    val recorder = voice ?: return checkNotNull(camera)
      .start()
    return withContext(Dispatchers.IO) {
      synchronized(recorder) {
        ensureActive()
        recorder.start(output, { main.post { onLimit() } }, { main.post { onError() } })
      }
      true
    }
  }

  suspend fun level(): Float {
    val recorder = voice ?: return 0f
    return withContext(Dispatchers.IO) { recorder.amplitude() }
  }

  suspend fun finish(): RecordingDraft? {
    if (null != camera && !camera.finish()) {
      return null
    }
    val duration = withContext(Dispatchers.IO) {
      voice?.stop()
      val metadata = MediaMetadataRetriever()
      try {
        metadata.setDataSource(output.absolutePath)
        val ms = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
          ?.toIntOrNull() ?: 0
        val hasAudio = "yes" == metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
        val hasVideo = "yes" == metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
        if (!RecordPolicy.accepts(video, hasAudio, hasVideo, ms, output.length()) ||
          !RecordPolicy.sameSession(owner, storage.notificationSession())
        ) {
          return@withContext null
        }
        ms
      } finally {
        metadata.release()
      }
    } ?: return null
    if (closed) {
      return null
    }
    delivered = true
    return RecordingDraft(output, video, duration, owner)
  }

  fun cancel() {
    if (closed) {
      return
    }
    closed = true
    try {
      camera?.cancel()
    } finally {
      if (!delivered) {
        // Waiting for MediaRecorder.prepare or stop under the same monitor must never block a gesture.
        Dispatchers.IO.dispatch(EmptyCoroutineContext) {
          voice?.cancel()
          output.delete()
        }
      }
    }
  }
}
