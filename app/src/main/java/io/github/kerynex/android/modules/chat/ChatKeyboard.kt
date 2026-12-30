package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.R
import io.github.kerynex.android.modules.chat.recording.EmojiKeyboardDrawable
import io.github.kerynex.android.ktv.dpi
import android.animation.ValueAnimator
import androidx.core.animation.doOnEnd
import androidx.core.view.doOnPreDraw
import kotlinx.coroutines.*
import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import io.github.kerynex.android.widgets.*

internal fun keyboardHeight(ime: Int, bars: Int) = (ime - bars).coerceAtLeast(0)

internal class ChatKeyboard(
  private val root: View,
  private val input: EditText,
  private val tray: FrameLayout,
  private val toggle: ImageButton,
  private val insert: (String) -> Unit
) {
  private val context = input.context
  private val controller get() = WindowCompat.getInsetsController((context as android.app.Activity).window, input)
  private val prefs = context.getSharedPreferences("keyboard_heights", Context.MODE_PRIVATE)
  private val key = context.resources.configuration.run { "$orientation-$screenWidthDp-$densityDpi" }
  private val ime = WindowInsetsCompat.Type.ime()
  private var measured = 0
  private var current = 0
  private var target = 0
  private var animating = false
  private var startHeight = 0
  private var motion: ValueAnimator? = null
  private var loading: Job? = null
  private val grid get() = tray.getChildAt(0)?.tag as? RecyclerListView

  private fun fillTray() {
    if (!emoji || !tray.isAttachedToWindow) {
      return
    }
    if (0 < tray.childCount) {
      grid?.doOnPreDraw { grid?.let(CardClock::play) }
      return
    }
    loading?.cancel()
    loading = CoroutineScope(Dispatchers.Main.immediate)
      .launch {
        val picker = context.emojiPicker(insert)
        if (isActive && emoji && tray.isAttachedToWindow) {
          tray.addView(picker, MATCH_PARENT, MATCH_PARENT)
        }
      }
  }

  private fun stopTray() {
    loading?.cancel()
    grid?.let(CardClock::stop)
  }
  private var emoji = false
  private var switching = false
  private val cancelSwitch = Runnable {
    if (animating) {
      return@Runnable
    }
    switching = false
    if (0 == target) {
      showToggle(true)
      emoji = true
      fillTray()
    }
    settle()
  }

  init {
    ViewCompat.setWindowInsetsAnimationCallback(root, object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
      override fun onPrepare(animation: WindowInsetsAnimationCompat) {
        if (0 != (animation.typeMask and ime)) {
          startHeight = current
          animating = true
        }
      }

      override fun onProgress(value: WindowInsetsCompat, running: MutableList<WindowInsetsAnimationCompat>): WindowInsetsCompat {
        if (animating && !emoji && !switching) {
          val height = keyboardHeight(value.getInsets(ime).bottom, value.getInsets(WindowInsetsCompat.Type.systemBars()).bottom)
          // Some IMEs deliver the final insets before onPrepare. Never collapse an occupied tray
          // to the partial height of an opening keyboard.
          render(height.coerceIn(minOf(startHeight, target), maxOf(startHeight, target)))
        }
        return value
      }

      override fun onEnd(animation: WindowInsetsAnimationCompat) {
        if (0 != (animation.typeMask and ime)) {
          animating = false
          if (switching && 0 < target) {
            switching = false
            tray.removeCallbacks(cancelSwitch)
          } else if (switching) {
            tray.removeCallbacks(cancelSwitch)
            tray.postDelayed(cancelSwitch, 650)
          }
          settle()
        }
      }
    })
    input.setOnClickListener {
      if (emoji) {
        showKeyboard()
      }
    }
    toggle.setOnClickListener {
      if (emoji) {
        showKeyboard()
      } else {
        showEmoji()
      }
    }
  }

  fun insets(value: Int) {
    target = value
    if (!animating && !switching) {
      settle()
    }
  }

  private fun settle() {
    if (switching) {
      return
    }
    if (0 < target && !emoji) {
      motion?.cancel()
      measured = target
      if (target != prefs.getInt(key, 0)) {
        prefs.edit()
          .putInt(key, target)
          .apply()
      }
    }
    render(target)
  }

  private fun fallback(): Int {
    val cached = prefs.getInt(key, 0)
    val estimate = (root.height * 0.36f).toInt()
      .coerceIn(144.dpi, 320.dpi)
    return (if (0 < cached) cached else estimate).coerceAtMost((root.height - 120.dpi).coerceAtLeast(0))
  }

  private fun render(value: Int) {
    if (motion?.isRunning ?: false) {
      return
    }
    val height = if (emoji || switching) measured.takeIf { 0 < it } ?: fallback() else value
    resize(height)
    tray.getChildAt(0)?.isVisible = emoji || switching
  }

  private fun resize(height: Int) {
    if (height != current) {
      current = height
      tray.layoutParams = tray.layoutParams.apply { this.height = height }
    }
  }

  private fun animatePanel(end: Int) {
    motion?.cancel()
    motion = ValueAnimator.ofInt(current, end)
      .apply {
        this.duration = 210
        this.interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0.2f, 1f)
        addUpdateListener { resize(it.animatedValue as Int) }
        start()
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
    tray.removeCallbacks(cancelSwitch)
    switching = false
    emoji = true
    if (0 < target) {
      measured = target
    }
    showToggle(true)
    tray.getChildAt(0)?.isVisible = true
    if (0 == target && !animating) {
      animatePanel(measured.takeIf { 0 < it } ?: fallback())
    } else {
      motion?.cancel()
      render(target)
    }
    val running = motion
    if (null != running && running.isRunning) {
      running.doOnEnd { fillTray() }
    } else {
      fillTray()
    }
    controller.hide(ime)
  }

  private fun showKeyboard() {
    motion?.cancel()
    emoji = false
    stopTray()
    switching = true
    showToggle(false)
    input.requestFocus()
    controller.show(ime)
    tray.postDelayed(cancelSwitch, 650)
  }

  fun close(): Boolean {
    val handled = emoji || switching || 0 < target
    tray.removeCallbacks(cancelSwitch)
    emoji = false
    stopTray()
    switching = false
    showToggle(false)
    input.hideIme()
    if (handled && 0 == target) {
      animatePanel(0)
    } else {
      render(target)
    }
    return handled
  }

  fun destroy() {
    emoji = false
    stopTray()
    motion?.cancel()
    tray.removeCallbacks(cancelSwitch)
    (toggle.drawable as? EmojiKeyboardDrawable)?.transition?.finish()
    ViewCompat.setWindowInsetsAnimationCallback(root, null)
  }
}
