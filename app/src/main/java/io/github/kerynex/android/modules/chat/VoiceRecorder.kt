package io.github.kerynex.android.modules.chat

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import io.github.kerynex.android.modules.chat.recording.RecordPolicy
import java.io.File

data class VoiceRecording(
  val file: File,
  val durationMs: Int
)

class VoiceRecorder(private val context: Context) {
  @Volatile private var recorder: MediaRecorder? = null
  @Volatile private var limited = false
  private var outputFile: File? = null
  private var startedAtMs: Long = 0L

  val isRecording: Boolean
    get() = null != recorder

  @Synchronized
  fun start() {
    check(null == recorder)
    start(File.createTempFile("kerynex_voice_", ".m4a", context.cacheDir), null, null)
  }

  @Synchronized
  internal fun start(target: File, onLimit: (() -> Unit)?, onError: (() -> Unit)?) {
    check(null == recorder)
    limited = false
    val nextRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      MediaRecorder(context)
    } else {
      @Suppress("DEPRECATION")
      MediaRecorder()
    }

    try {
      nextRecorder.apply {
        this.setAudioSource(MediaRecorder.AudioSource.MIC)
        this.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        this.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        this.setAudioEncodingBitRate(96_000)
        this.setAudioSamplingRate(44_100)
        if (null != onLimit) {
          this.setMaxDuration(RecordPolicy.AUDIO_LIMIT_MS)
          this.setMaxFileSize(RecordPolicy.MAX_BYTES)
          this.setOnInfoListener { source, what, _ ->
            if (source === recorder && !limited &&
              (MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED == what || MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED == what)
            ) {
              this@VoiceRecorder.limited = true
              onLimit()
            }
          }
          this.setOnErrorListener { source, _, _ ->
            if (source === recorder) {
              onError?.invoke()
            }
          }
        }
        this.setOutputFile(target.absolutePath)
        this.prepare()
        this.start()
      }
      outputFile = target
      recorder = nextRecorder
      startedAtMs = SystemClock.elapsedRealtime()
    } catch (x: Throwable) {
      runCatching { nextRecorder.release() }
      target.delete()
      throw x
    }
  }

  @Synchronized
  internal fun amplitude(): Float {
    val peak = runCatching { recorder?.maxAmplitude }
      .getOrNull() ?: 0
    return kotlin.math.sqrt((peak / 32767f).coerceIn(0f, 1f))
  }

  @Synchronized
  fun stop(): VoiceRecording {
    val activeRecorder = checkNotNull(recorder)
    val target = checkNotNull(outputFile)
    val elapsed = (SystemClock.elapsedRealtime() - startedAtMs)
      .coerceAtMost(Int.MAX_VALUE.toLong())
      .toInt()
    try {
      activeRecorder.stop()
    } catch (x: Throwable) {
      // A limit notification can race Android's automatic stop. The session verifies the tracks afterwards.
      if (!limited) {
        target.delete()
        throw x
      }
    } finally {
      runCatching { activeRecorder.release() }
      recorder = null
      outputFile = null
      startedAtMs = 0L
    }
    return VoiceRecording(target, elapsed)
  }

  @Synchronized
  fun cancel() {
    val target = outputFile
    recorder?.let { activeRecorder ->
      runCatching { activeRecorder.stop() }
      runCatching { activeRecorder.release() }
    }
    recorder = null
    outputFile = null
    startedAtMs = 0L
    target?.delete()
  }
}
