package io.github.kerynex.android.modules.chat

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.RequestManager
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.target.DrawableImageViewTarget
import com.bumptech.glide.request.transition.DrawableCrossFadeTransition
import com.bumptech.glide.request.transition.Transition
import io.github.kerynex.android.ktv.dpi
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal class MessageThumbnail(context: Context, attrs: AttributeSet?, style: Int) : AppCompatImageView(context, attrs, style) {
  constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
  constructor(context: Context) : this(context, null)

  private var photoWidth = 0
  private var photoHeight = 0
  private var resolve: ((Boolean) -> Job?)? = null
  private var pending: Job? = null
  private var requests: RequestManager? = null
  private val retry = Runnable { pending = resolve?.invoke(true) }

  fun photo(width: Int, height: Int) {
    val valid = 0 < width && 0 < height
    photoWidth = if (valid) width else 1
    photoHeight = if (valid) height else 1
    scaleType = ScaleType.FIT_CENTER
    requestLayout()
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    if (0 == photoWidth) {
      super.onMeasure(widthMeasureSpec, heightMeasureSpec)
      return
    }
    // The shared element follows the photo's bounds. Use one scale before rounding either side.
    val widthLimit = resolveSize(202.dpi, widthMeasureSpec)
    val heightLimit = resolveSize(290.dpi, heightMeasureSpec)
    val fitByWidth = widthLimit.toLong() * photoHeight <= heightLimit.toLong() * photoWidth
    val source = if (fitByWidth) photoWidth else photoHeight
    val target = if (fitByWidth) widthLimit else heightLimit
    val width = (photoWidth.toDouble() * target / source).roundToInt()
      .coerceAtLeast(1)
    val height = (photoHeight.toDouble() * target / source).roundToInt()
      .coerceAtLeast(1)
    setMeasuredDimension(resolveSize(width, widthMeasureSpec), resolveSize(height, heightMeasureSpec))
  }

  fun preview(source: String) {
    resolve = {
      display(source, true)
      null
    }
  }

  fun load(scope: CoroutineScope, presenter: ChatPresenter, fileId: String) {
    if (fileId.isBlank()) {
      return
    }
    resolve = { refresh ->
      scope.launch {
        val source = try {
          presenter.thumbnailSource(fileId, refresh)
        } catch (x: Throwable) {
          ensureActive()
          return@launch
        }
        ensureActive()
        if (isAttachedToWindow) {
          display(source, refresh)
        }
      }
    }
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    pending = resolve?.invoke(false)
  }

  override fun onDetachedFromWindow() {
    removeCallbacks(retry)
    pending?.cancel()
    pending = null
    requests?.clear(this)
    requests = null
    super.onDetachedFromWindow()
  }

  private fun display(source: String, refreshed: Boolean) {
    val manager = Glide.with(this)
    requests = manager
    val request = manager.load(source)
      .diskCacheStrategy(DiskCacheStrategy.NONE)
      .disallowHardwareConfig()
    if (ScaleType.CENTER_CROP == scaleType) {
      request.centerCrop()
    } else {
      request.fitCenter()
    }
    request.into(object : DrawableImageViewTarget(this) {
      override fun onResourceReady(resource: Drawable, transition: Transition<in Drawable>?) {
        // A memory hit before layout already participates in the history's entrance animation.
        val fade = if (isLaidOut && ValueAnimator.areAnimatorsEnabled()) DrawableCrossFadeTransition(160, true) else null
        super.onResourceReady(resource, fade)
      }

      override fun onLoadFailed(errorDrawable: Drawable?) {
        super.onLoadFailed(errorDrawable)
        // A cache cleanup can remove the file while its address is still warm.
        if (!refreshed && isAttachedToWindow) {
          post(retry)
        }
      }
    })
  }
}
