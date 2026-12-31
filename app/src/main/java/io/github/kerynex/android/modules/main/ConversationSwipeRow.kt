package io.github.kerynex.android.modules.main

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import kotlin.math.abs

internal class ConversationSwipes {
  private var current: ConversationSwipeRow? = null

  fun begin(row: ConversationSwipeRow) {
    if (row !== current) {
      close()
    }
  }

  fun opened(row: ConversationSwipeRow) {
    begin(row)
    current = row
  }

  fun release(row: ConversationSwipeRow) {
    if (current === row) {
      current = null
    }
  }

  fun close(): Boolean {
    val row = current ?: return false
    row.close()
    return true
  }
}

internal class ConversationSwipeRow(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
  constructor(context: Context) : this(context, null)

  private val actionWidth = 88.dpi
  private val slop = ViewConfiguration.get(context).scaledTouchSlop
  private val fling = 520.dpi
  private lateinit var content: View
  private lateinit var swipes: ConversationSwipes
  private var downX = 0f
  private var downY = 0f
  private var initial = 0f
  private var dragging = false
  private var tracking = false
  private var expanded = false
  private var startedOpen = false
  private var velocity: VelocityTracker? = null
  private val remove = context.label(context.caption(R.string.chat_action_delete), 16, context.colors.onError, true)
    .center()

  fun bind(row: View, owner: ConversationSwipes, delete: () -> Unit) {
    swipes = owner
    content = row
    val request = {
      close()
      delete()
    }
    remove.press(context.colors.error, 0, request)
    remove.isVisible = false
    addView(remove, LayoutParams(actionWidth, LayoutParams.MATCH_PARENT, Gravity.RIGHT))
    row.setOnLongClickListener {
      settle(!expanded)
      true
    }
    ViewCompat.addAccessibilityAction(row, context.getString(R.string.chat_action_delete)) { _, _ ->
      request()
      true
    }
    addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
  }

  override fun dispatchTouchEvent(event: MotionEvent): Boolean {
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        swipes.begin(this)
        content.animate()
          .cancel()
        startedOpen = expanded
        initial = content.translationX
        downX = event.x
        downY = event.y
        tracking = downX < width + initial
        dragging = false
        if (tracking) {
          velocity?.recycle()
          velocity = VelocityTracker.obtain()
          // Keep the pager out until we know whether this is a row swipe or a vertical scroll.
          parent.requestDisallowInterceptTouchEvent(true)
        }
      }
      MotionEvent.ACTION_MOVE -> if (tracking && !dragging) {
        val dx = event.x - downX
        val dy = event.y - downY
        if (abs(dx) > slop || abs(dy) > slop) {
          if (abs(dx) > abs(dy) && (0f > dx || 0f > initial)) {
            dragging = true
            swipes.opened(this)
            remove.isVisible = true
          } else {
            tracking = false
            parent.requestDisallowInterceptTouchEvent(false)
          }
        }
      }
    }
    velocity?.addMovement(event)
    if (dragging && MotionEvent.ACTION_MOVE == event.actionMasked) {
      content.translationX = (initial + event.x - downX)
        .coerceIn(-actionWidth.toFloat(), 0f)
    }
    val handled = super.dispatchTouchEvent(event)
    if (MotionEvent.ACTION_UP == event.actionMasked || MotionEvent.ACTION_CANCEL == event.actionMasked) {
      if (dragging) {
        velocity?.computeCurrentVelocity(1000)
        val vx = velocity?.xVelocity ?: 0f
        val open = when {
          MotionEvent.ACTION_CANCEL == event.actionMasked -> expanded
          abs(vx) > fling                                -> 0f > vx
          else                                           -> -content.translationX >= actionWidth / 2f
        }
        settle(open)
      } else if (tracking && startedOpen && MotionEvent.ACTION_UP == event.actionMasked) {
        close()
      } else if (0f != initial && !expanded) {
        close()
      }
      velocity?.recycle()
      velocity = null
      dragging = false
      tracking = false
    }
    return handled
  }

  override fun onInterceptTouchEvent(event: MotionEvent) = dragging || (expanded && tracking)

  override fun onTouchEvent(event: MotionEvent) = dragging || expanded || super.onTouchEvent(event)

  fun close() = settle(false)

  private fun settle(open: Boolean) {
    expanded = open
    if (open) {
      swipes.opened(this)
      remove.isVisible = true
    } else {
      swipes.release(this)
    }
    content.animate()
      .translationX(if (open) -actionWidth.toFloat() else 0f)
      .setDuration(180L)
      .setInterpolator(DecelerateInterpolator())
      .withEndAction { remove.isVisible = expanded }
      .start()
  }

  override fun onDetachedFromWindow() {
    velocity?.recycle()
    velocity = null
    if (::content.isInitialized) {
      content.animate()
        .cancel()
      content.translationX = 0f
      expanded = false
      remove.isVisible = false
      swipes.release(this)
    }
    super.onDetachedFromWindow()
  }
}
