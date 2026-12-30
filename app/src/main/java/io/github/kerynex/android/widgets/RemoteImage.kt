package io.github.kerynex.android.widgets

import android.view.View
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import io.github.kerynex.android.core.MediaCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal fun ImageView.loadCached(url: String?, circle: Boolean = false) {
  if (url.isNullOrBlank()) {
    return
  }

  fun display(model: Any) {
    val request = Glide.with(this)
      .load(model)
      .diskCacheStrategy(DiskCacheStrategy.NONE)
      .disallowHardwareConfig()
    if (circle) {
      request.circleCrop()
        .transition(DrawableTransitionOptions.withCrossFade())
    }
    request.into(this)
      .clearOnDetach()
  }

  if (!url.startsWith("https://") && !url.startsWith("http://")) {
    display(url)
    return
  }
  val listener = object : View.OnAttachStateChangeListener {
    private var job: Job? = null

    override fun onViewAttachedToWindow(view: View) {
      val attached = this
      job = CoroutineScope(Dispatchers.Main.immediate)
        .launch {
          val file = runCatching { MediaCache.remote(context.applicationContext, url) }
            .getOrNull() ?: return@launch
          ensureActive()
          if (view.isAttachedToWindow) {
            display(file)
            removeOnAttachStateChangeListener(attached)
          }
        }
    }

    override fun onViewDetachedFromWindow(view: View) {
      job?.cancel()
      job = null
    }
  }
  addOnAttachStateChangeListener(listener)
  if (isAttachedToWindow) {
    listener.onViewAttachedToWindow(this)
  }
}
