package io.github.kerynex.android.modules.chat

internal data class VoiceSlot(val label: Int, val track: Int, val width: Int)

internal fun voiceSeconds(durationMs: Int): Int = 1 + (durationMs.coerceAtLeast(1) - 1) / 1000

internal fun voiceSlot(available: Int, label: Int, gap: Int, minimum: Int, preferred: Int): VoiceSlot {
  val width = available.coerceAtLeast(0)
  val spacing = minOf(gap, width)
  val space = width - spacing
  // On narrow screens share the touch area before giving extra space to the duration.
  val target = minOf(minimum, space / 2)
  val caption = label.coerceIn(target, space - target)
  val track = minOf(preferred, space - caption)
  return VoiceSlot(caption, track, caption + spacing + track)
}
