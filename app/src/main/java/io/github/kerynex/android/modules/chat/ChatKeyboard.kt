package io.github.kerynex.android.modules.chat

import android.animation.ValueAnimator
import android.content.Context
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.core.animation.doOnEnd
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.chat.recording.EmojiKeyboardDrawable
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*

internal fun keyboardHeight(ime: Int, bars: Int) = (ime - bars).coerceAtLeast(0)

internal class ChatKeyboard(
  private val input: EditText,
  private val tray: FrameLayout,
  private val toggle: ImageButton,
  private val insert: (String) -> Unit
) {
  private val context = input.context
  private val controller get() = WindowCompat.getInsetsController((context as android.app.Activity).window, input)
  private val prefs = context.getSharedPreferences("keyboard_heights", Context.MODE_PRIVATE)
  private val config = context.resources.configuration
  private val key = config.run { "$orientation-$screenWidthDp-$densityDpi" }
  private val fallback = (config.screenHeightDp * .36f).toInt().coerceIn(144, 320).dpi
  private val maximum = (config.screenHeightDp - 120).coerceAtLeast(144).dpi
  private val heights = ComposerHeight(prefs.getInt(key, fallback).coerceIn(1, maximum))
  private val ime = WindowInsetsCompat.Type.ime()
  private val bars = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
  private val panel = FrameLayout(context).apply { this.isVisible = false }
  private val grid get() = panel.getChildAt(0)?.tag as? RecyclerListView
  private var active = false
  private var following = false
  private var transition: WindowInsetsAnimationCompat? = null
  private var target = 0
  private var loading: Job? = null
  private val load = Runnable {
    if (!active || !heights.emoji || !panel.isAttachedToWindow) {
      return@Runnable
    }
    if (null != grid) {
      panel.doOnPreDraw { grid?.let(CardClock::play) }
    } else if (null == loading) {
      loading = MainScope().launch {
        try {
          val picker = context.emojiPicker(insert)
          if (active && heights.emoji && panel.isAttachedToWindow) {
            panel.removeAllViews()
            panel.addView(picker, MATCH_PARENT, MATCH_PARENT)
          }
        } finally {
          loading = null
        }
      }
    }
  }
  private val motion = ValueAnimator().apply {
    this.duration = 235L
    this.interpolator = PathInterpolator(.2f, 0f, 0f, 1f)
    this.addUpdateListener { this@ChatKeyboard.resize(it.animatedValue as Int) }
    this.doOnEnd {
      if (active && heights.emoji) {
        panel.postOnAnimation(load)
      }
    }
  }
  private val remember = Runnable {
    val height = heights.keyboard
    if (active && !heights.emoji && 96.dpi <= height && height != prefs.getInt(key, 0)) {
      prefs.edit().putInt(key, height).apply()
    }
  }
  private val uncover = Runnable {
    if (!heights.emoji) {
      panel.isVisible = false
      // A floating or hardware keyboard can take focus without occupying the bottom edge.
      if (heights.waiting) {
        heights.reset()
        animateTo(0)
      }
    }
  }

  init {
    tray.addView(panel, MATCH_PARENT, MATCH_PARENT)
    input.setOnClickListener {
      if (heights.emoji) {
        showKeyboard()
      }
    }
    toggle.setOnClickListener {
      if (heights.emoji) {
        showKeyboard()
      } else {
        showEmoji()
      }
    }
  }

  private fun height(insets: WindowInsetsCompat) =
    keyboardHeight(insets.getInsets(ime).bottom, insets.getInsets(bars).bottom).coerceAtMost(maximum)

  // Search can release focus before its IME has finished closing.
  private val ownsKeyboard get() = input.hasFocus() || 0 < heights.keyboard || heights.emoji || heights.waiting

  private val animation = object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
    override fun onPrepare(animation: WindowInsetsAnimationCompat) {
      if (active && 0 != (animation.typeMask and ime)) {
        transition = animation
        following = ownsKeyboard && !heights.emoji && !heights.waiting && !panel.isVisible
        if (following) {
          motion.cancel()
        }
      }
    }

    override fun onProgress(insets: WindowInsetsCompat, runningAnimations: MutableList<WindowInsetsAnimationCompat>): WindowInsetsCompat {
      if (active && following && null != transition) {
        resize(height(insets))
      }
      return insets
    }

    override fun onEnd(animation: WindowInsetsAnimationCompat) {
      if (animation !== transition) {
        return
      }
      transition = null
      following = false
      if (active) {
        ViewCompat.getRootWindowInsets(tray)?.let(::applyInsets)
        if (!heights.emoji && 0 < heights.keyboard) {
          tray.removeCallbacks(uncover)
          uncover.run()
        }
      }
    }
  }

  private fun applyInsets(insets: WindowInsetsCompat) {
    val next = if (ownsKeyboard) height(insets) else 0
    val previous = heights.keyboard
    heights.report(next, panel.isVisible)
    if (heights.waiting && previous > 0 && next == 0) {
      tray.removeCallbacks(uncover)
      tray.postDelayed(uncover, 900L)
    }
    if (!heights.emoji && 0 < next) {
      tray.removeCallbacks(remember)
      tray.postDelayed(remember, 150L)
      if (panel.isVisible) {
        tray.removeCallbacks(uncover)
        tray.postDelayed(uncover, 320L)
      }
    }
    // The final insets arrive before the animation frames. Avoid laying out at the
    // destination first or applying a second easing curve to the system animation.
    if (following && (0 == previous || 0 == next || next == previous)) {
      target = heights.reserved
    } else {
      following = false
      animateTo(heights.reserved)
    }
  }

  private fun resize(height: Int) {
    if (tray.layoutParams.height != height) {
      tray.layoutParams = tray.layoutParams.apply { this.height = height }
    }
  }

  private fun animateTo(height: Int) {
    val current = tray.layoutParams.height
    if (height == target && (motion.isRunning || current == height)) {
      return
    }
    target = height
    motion.cancel()
    if (current != height) {
      motion.setIntValues(current, height)
      motion.start()
    }
  }

  private fun showToggle(keyboard: Boolean) {
    val icon = toggle.drawable
    if (icon is EmojiKeyboardDrawable) {
      icon.transition.change(keyboard, toggle.isShown)
    } else {
      toggle.setImageDrawable(context.symbol(if (keyboard) Glyph.KEYBOARD else Glyph.EMOJI))
    }
    val description = if (keyboard) R.string.rec_keyboard else R.string.chat_emoji
    toggle.setTag(R.id.localized_description, description)
    toggle.contentDescription = context.getString(description)
  }

  private fun showEmoji() {
    following = false
    tray.removeCallbacks(uncover)
    heights.showEmoji()
    input.showSoftInputOnFocus = false
    input.requestFocus()
    panel.isVisible = true
    showToggle(true)
    animateTo(heights.reserved)
    if (!motion.isRunning) {
      panel.postOnAnimation(load)
    }
    controller.hide(ime)
  }

  private fun showKeyboard() {
    following = false
    heights.requestKeyboard()
    showToggle(false)
    input.showSoftInputOnFocus = true
    input.requestFocus()
    tray.removeCallbacks(uncover)
    tray.postDelayed(uncover, 900L)
    controller.show(ime)
  }

  fun close(): Boolean {
    val handled = heights.emoji || heights.waiting || 0 < heights.keyboard
    if (!handled) {
      return false
    }
    val handoff = heights.emoji || heights.waiting
    tray.removeCallbacks(uncover)
    panel.removeCallbacks(load)
    grid?.let(CardClock::stop)
    panel.isVisible = false
    showToggle(false)
    input.showSoftInputOnFocus = true
    input.hideIme()
    if (handoff) {
      following = false
      heights.reset()
      animateTo(0)
    }
    return true
  }

  fun start() {
    active = true
    ViewCompat.setOnApplyWindowInsetsListener(tray) { _, insets ->
      if (active) {
        applyInsets(insets)
      }
      insets
    }
    ViewCompat.setWindowInsetsAnimationCallback(tray, animation)
    ViewCompat.requestApplyInsets(tray)
  }

  fun stop() {
    if (!active) {
      return
    }
    active = false
    following = false
    transition = null
    ViewCompat.setWindowInsetsAnimationCallback(tray, null)
    ViewCompat.setOnApplyWindowInsetsListener(tray, null)
    tray.removeCallbacks(remember)
    tray.removeCallbacks(uncover)
    panel.removeCallbacks(load)
    loading?.cancel()
    grid?.let(CardClock::stop)
    motion.cancel()
    if (input.hasFocus()) {
      input.hideIme()
    }
    heights.reset()
    panel.isVisible = false
    input.showSoftInputOnFocus = true
    showToggle(false)
    (toggle.drawable as? EmojiKeyboardDrawable)?.transition?.finish()
    target = 0
    resize(0)
  }
}
