package io.github.kerynex.android.modules.chat.recording

internal object RecordPolicy {
  const val HOLD_MS = 180L
  const val MIN_MS = 500L
  const val AUDIO_LIMIT_MS = 300_000
  const val VIDEO_LIMIT_MS = 60_000L
  const val MAX_BYTES = 16L * 1024 * 1024

  fun canFinish(started: Long, now: Long) = 0L < started && MIN_MS <= now - started

  fun accepts(video: Boolean, audioTrack: Boolean, videoTrack: Boolean, durationMs: Int, bytes: Long): Boolean {
    return audioTrack && video == videoTrack && MIN_MS <= durationMs && bytes in 1..MAX_BYTES
  }

  fun sameSession(owner: String, current: String) = owner.isNotBlank() && owner == current
}
