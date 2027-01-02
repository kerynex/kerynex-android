package io.github.kerynex.android.modules.chat

import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.*
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.target.DrawableImageViewTarget
import com.bumptech.glide.request.transition.Transition
import io.github.kerynex.android.R
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.core.MediaCache
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import java.lang.ref.WeakReference
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.*

internal class MediaViewer(viewport: View?, private val open: (BaseActivity) -> Unit) {
  constructor(open: (BaseActivity) -> Unit) : this(null, open)

  private val viewport = viewport?.let { WeakReference(it) }

  fun play(url: String, video: Boolean) {
    if (video) {
      show(null, true) { url }
    } else {
      play { url }
    }
  }

  fun play(resolve: suspend () -> String) {
    open(PreviewActivity(PreviewKind.AUDIO, resolve))
  }

  fun show(source: View?, video: Boolean, resolve: suspend () -> String) {
    val page = PreviewActivity(if (video) PreviewKind.VIDEO else PreviewKind.IMAGE, resolve)
    val content = viewport
    // Decide before the keyboard closes. A clipped opening must also return normally.
    if (null != source && source.canShare(content)) {
      val reference = WeakReference(source)
      val id = source.tag
      page.origin = {
        reference.get()
          ?.takeIf { it.tag == id && it.canShare(content) }
      }
    }
    open(page)
  }
}

private fun View.canShare(viewport: WeakReference<View>?): Boolean {
  if (null == viewport) {
    return isAttachedToWindow
  }
  val list = viewport.get() ?: return false
  if (!isShown || !list.isShown || 0f >= alpha || 0f >= list.alpha) {
    return false
  }
  if (this is MessageThumbnail && null == drawable) {
    return false
  }
  val media = Rect()
  val content = Rect()
  return getGlobalVisibleRect(media) && width == media.width() && height == media.height() &&
    list.getGlobalVisibleRect(content) && content.contains(media)
}

private enum class PreviewKind { IMAGE, VIDEO, AUDIO }

private class PreviewActivity(private val kind: PreviewKind, private val resolve: suspend () -> String) : BaseActivity("preview") {
  override val fullscreen = PreviewKind.AUDIO != kind
  private var player: ExoPlayer? = null
  private var ticker: Job? = null
  private var gesture: ZoomGesture? = null
  private lateinit var glyph: PlayPauseDrawable
  private var resume = false

  override fun onCreateView(): View = with(host) {
    glyph = PlayPauseDrawable(colors.white)
    val root = FrameLayout(host)
    root.setBackgroundColor(colors.black)
    val area = FrameLayout(host)
    root.addView(area, -1, -1)
    val photo = ImageView(host)
      .apply { this.scaleType = ImageView.ScaleType.FIT_CENTER }
    val texture = TextureView(host)
    val hasPlayer = PreviewKind.IMAGE != kind
    val content = if (hasPlayer) texture else photo
    sharedElement = content
    area.addView(content, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
    var mediaWidth = 0
    var mediaHeight = 0
    fun resize() {
      if (0 >= mediaWidth || 0 >= mediaHeight || 0 >= area.width || 0 >= area.height) {
        return
      }
      val scale = minOf(area.width.toFloat() / mediaWidth, area.height.toFloat() / mediaHeight)
      val width = (scale * mediaWidth).roundToInt()
        .coerceAtLeast(1)
      val height = (scale * mediaHeight).roundToInt()
        .coerceAtLeast(1)
      if (content.layoutParams.width != width || content.layoutParams.height != height) {
        content.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.CENTER)
      }
    }
    fun fit(width: Int, height: Int) {
      mediaWidth = width
      mediaHeight = height
      resize()
    }
    area.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> resize() }
    val controls = row()
      .apply {
        this.setBackgroundColor(colors.chatMediaControlsScrim)
        this.pad(12, 10)
        this.isVisible = hasPlayer
        if (PreviewKind.VIDEO == kind) {
          ViewCompat.setOnApplyWindowInsetsListener(this) { view, value ->
            val safe = value.getInsets(WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.mandatorySystemGestures())
            view.setPadding(12.dpi + safe.left, 10.dpi, 12.dpi + safe.right, 10.dpi + safe.bottom)
            value
          }
        }
      }
    root.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    val wait = ProgressBar(host)
    root.addView(wait, FrameLayout.LayoutParams(42.dpi, 42.dpi, Gravity.CENTER))
    gesture = ZoomGesture(area, content) {
      if (hasPlayer) {
        controls.isVisible = !controls.isVisible
      } else {
        back()
      }
    }
    lifetime.launch {
      try {
        val resolved = resolve()
        val uri = if (resolved.startsWith("https://") || resolved.startsWith("http://")) {
          Uri.fromFile(MediaCache.remote(applicationContext, resolved))
        } else {
          Uri.parse(resolved)
        }
        ensureActive()
        if (!hasPlayer) {
          Glide.with(photo)
            .load(uri)
            .placeholder(photo.drawable)
            .transition(DrawableTransitionOptions.withCrossFade(120))
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .disallowHardwareConfig()
            .fitCenter()
            .into(object : DrawableImageViewTarget(photo) {
              override fun onResourceReady(resource: Drawable, transition: Transition<in Drawable>?) {
                super.onResourceReady(resource, transition)
                wait.isVisible = false
                fit(resource.intrinsicWidth, resource.intrinsicHeight)
              }

              override fun onLoadFailed(errorDrawable: Drawable?) {
                super.onLoadFailed(errorDrawable)
                wait.isVisible = false
                notice(getString(R.string.preview_error))
              }
            })
            .clearOnDetach()
          return@launch
        }
        val playback = ExoPlayer.Builder(host)
          .build()
        player = playback
        val button = controls.put(ImageButton(host)
          .apply {
            this.setImageDrawable(glyph)
            this.contentDescription = getString(R.string.preview_play)
            this.press(radius = 24) {
              if (playback.isPlaying) {
                playback.pause()
              } else {
                if (Player.STATE_ENDED == playback.playbackState) {
                  playback.seekTo(0)
                }
                playback.play()
              }
            }
            this.pad(10, 10)
            this.scaleType = ImageView.ScaleType.FIT_CENTER
          }, 48.dpi, 48.dpi)
        val bar = controls.grow(SeekBar(host))
        val time = controls.put(label(size = 14, color = colors.white))
        bar.max = 1000
        bar.contentDescription = getString(R.string.preview_position)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
          override fun onProgressChanged(view: SeekBar, value: Int, user: Boolean) {}
          override fun onStartTrackingTouch(view: SeekBar) {}
          override fun onStopTrackingTouch(view: SeekBar) {
            if (0 < playback.duration) {
              playback.seekTo(playback.duration * view.progress / view.max)
            }
          }
        })
        bindPlayer(playback, button, texture, wait, ::fit)
        track(playback, bar, time)
        playback.setMediaItem(MediaItem.fromUri(uri))
        playback.prepare()
        playback.playWhenReady = visible
        resume = !visible
      } catch (x: Throwable) {
        ensureActive()
        wait.isVisible = false
        notice(getString(R.string.preview_error))
      }
    }
    root
  }

  private fun bindPlayer(playback: ExoPlayer, button: ImageButton, texture: TextureView, wait: ProgressBar, fit: (Int, Int) -> Unit) {
    playback.setVideoTextureView(texture)
    playback.addListener(object : Player.Listener {
      override fun onVideoSizeChanged(videoSize: VideoSize) {
        fit(videoSize.width, videoSize.height)
      }

      override fun onPlaybackStateChanged(playbackState: Int) {
        wait.isVisible = Player.STATE_BUFFERING == playbackState
      }

      override fun onIsPlayingChanged(isPlaying: Boolean) {
        glyph.playing(isPlaying)
        button.contentDescription = host.getString(if (isPlaying) R.string.preview_pause else R.string.preview_play)
      }

      override fun onPlayerError(error: PlaybackException) {
        wait.isVisible = false
        host.notice(host.getString(R.string.preview_error))
      }
    })
  }

  private fun track(playback: ExoPlayer, bar: SeekBar, time: TextView) {
    fun stamp(ms: Long) = host.getString(R.string.media_timestamp, ms / 60000, ms / 1000 % 60)
    ticker = lifetime.launch {
      while (isActive) {
        if (visible) {
          val total = playback.duration.coerceAtLeast(0)
          val position = playback.currentPosition.coerceAtLeast(0)
          if (!bar.isPressed && 0 < total) {
            bar.progress = (position * bar.max / total).toInt()
          }
          time.text = host.getString(R.string.preview_times, stamp(position), stamp(total))
        }
        delay(250.milliseconds)
      }
    }
  }

  private var visible = false

  override fun onStart() {
    super.onStart()
    visible = true
    if (resume) {
      player?.play()
      resume = false
    }
  }

  override fun onStop() {
    visible = false
    resume = player?.playWhenReady ?: false
    player?.pause()
    super.onStop()
  }

  override fun onDestroy() {
    ticker?.cancel()
    gesture?.stop()
    player?.release()
    glyph.stop()
    super.onDestroy()
  }
}
