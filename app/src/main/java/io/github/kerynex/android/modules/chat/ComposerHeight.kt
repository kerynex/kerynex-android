package io.github.kerynex.android.modules.chat

// During a handoff only one surface owns the space below the input.
internal class ComposerHeight(private var preferred: Int) {
  var keyboard = 0
    private set
  var emoji = false
    private set
  var waiting = false
    private set

  val reserved get() = if (emoji || waiting) preferred else keyboard

  fun showEmoji() {
    emoji = true
    waiting = false
  }

  fun requestKeyboard() {
    waiting = emoji
    emoji = false
  }

  fun report(height: Int, panelVisible: Boolean = false) {
    // Some IMEs publish their target height, a transient zero, then the actual show animation.
    if (panelVisible && !emoji && height == 0) waiting = true
    keyboard = height
    if (!emoji && 0 < height) {
      preferred = height
      waiting = false
    }
  }

  fun reset() {
    keyboard = 0
    emoji = false
    waiting = false
  }
}
