package io.github.kerynex.android.modules.main

internal data class FloatingMenuMotion(
  val button: Float = 0f,
  val scrim: Float = 0f,
  val scan: Float = 0f,
  val friend: Float = 0f,
  val group: Float = 0f
) {
  fun towards(open: Boolean, fraction: Float): FloatingMenuMotion {
    val elapsed = duration(open) * fraction.coerceIn(0f, 1f)
    fun ease(time: Float, length: Float): Float {
      val t = (time / length).coerceIn(0f, 1f)
      return t * t * (3f - 2f * t)
    }

    fun unfold(start: Float, delay: Float): Float {
      if (elapsed <= delay) {
        return start
      }
      val remaining = (1f - (elapsed - delay) / 212f).coerceIn(0f, 1f)
      return 1f - (1f - start) * remaining * remaining * (2.05f * remaining - 1.05f)
    }

    return if (open) {
      FloatingMenuMotion(
        button + (1f - button) * ease(elapsed, 156f),
        scrim + (1f - scrim) * ease(elapsed, 136f),
        unfold(scan, 88f),
        unfold(friend, 60f),
        unfold(group, 32f)
      )
    } else {
      FloatingMenuMotion(
        button * (1f - ease(elapsed, 144f)),
        scrim * (1f - ease(elapsed, 240f)),
        scan * (1f - ease(elapsed, 124f)),
        friend * (1f - ease(elapsed - 26f, 124f)),
        group * (1f - ease(elapsed - 52f, 124f))
      )
    }
  }

  companion object {
    fun duration(open: Boolean) = if (open) 300L else 240L
  }
}
