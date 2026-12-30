package io.github.kerynex.android.widgets

import android.animation.ValueAnimator
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.annotation.MainThread

// One frame callback for all running tracks. A stopped track never retains its owner here.
internal object MotionClock {
  val ease = AccelerateDecelerateInterpolator()
  private var running = emptyList<Track>()
  private val ticker = ValueAnimator.ofFloat(0f, 1f)
    .apply {
      this.duration = 60_000L
      this.repeatCount = ValueAnimator.INFINITE
      this.interpolator = LinearInterpolator()
      this.addUpdateListener { animator ->
        val time = animator.currentPlayTime
        // A completion callback can start or remove another track in this very frame.
        val tracks = MotionClock.running
        for (i in tracks.indices) {
          tracks[i].advance(time)
        }
      }
    }

  class Track(
    private val duration: Long,
    private val frame: (Float) -> Unit,
    private val completed: (Boolean) -> Unit = {}
  ) {
    private var previous = 0L
    private var forward = true
    private var position = 0L
    var active = false
      private set

    @MainThread
    fun play(open: Boolean = true) {
      forward = open
      if (!ValueAnimator.areAnimatorsEnabled() || position == destination()) {
        finish()
        return
      }
      if (!active) {
        active = true
        previous = if (ticker.isStarted) ticker.currentPlayTime else 0L
        running = running + this
        if (!ticker.isStarted) {
          ticker.start()
        }
      }
    }

    private fun destination() = if (forward) duration else 0L

    internal fun advance(now: Long) {
      if (!active) {
        return
      }
      val elapsed = (now - previous).coerceAtLeast(0L)
      previous = now
      position = (position + if (forward) elapsed else -elapsed).coerceIn(0L, duration)
      if (position == destination() || !ValueAnimator.areAnimatorsEnabled()) {
        finish()
      } else {
        frame(position.toFloat() / duration)
      }
    }

    @MainThread
    fun finish() {
      cancel()
      position = destination()
      frame(if (forward) 1f else 0f)
      completed(forward)
    }

    @MainThread
    fun cancel() {
      if (active) {
        active = false
        running = running - this
        if (running.isEmpty()) {
          ticker.cancel()
        }
      }
    }
  }
}
