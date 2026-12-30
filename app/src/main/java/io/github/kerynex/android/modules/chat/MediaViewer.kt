package io.github.kerynex.android.modules.chat

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.*
import android.widget.*
import androidx.core.view.isVisible
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.target.DrawableImageViewTarget
import com.bumptech.glide.request.transition.Transition
import io.github.kerynex.android.R
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.core.MediaCache
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.widgets.*
import java.lang.ref.WeakReference
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.*

internal class MediaViewer(private val open: (BaseActivity) -> Unit) {
  fun play(url: String) = show(null, true) { url }

  fun show(source: View?, video: Boolean, resolve: suspend () -> String) {
    val reference = WeakReference(source)
    val id = source?.tag
    val page = PreviewPage(video, resolve)
    if (null != source) {
      page.origin = { reference.get()
        ?.takeIf { it.tag == id && it.isAttachedToWindow } }
    }
    open(page)
  }
}

private class PreviewPage(private val video: Boolean, private val resolve: suspend () -> String) : BaseActivity("preview") {
  private var player: ExoPlayer? = null
  private var ticker: Job? = null
  private var gesture: ZoomGesture? = null
  private val glyph = PlayPauseDrawable()
  private var resume = false

  override fun onCreateView(): View = with(host) {
    val root = FrameLayout(host)
    root.setBackgroundColor(Color.BLACK)
    val area = FrameLayout(host)
    root.addView(area, -1, -1)
    val photo = ImageView(host)
    val texture = TextureView(host)
    val content = if (video) texture else photo
    sharedElement = content
    area.addView(content, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
    fun fit(width: Int, height: Int) {
      if (0 >= width || 0 >= height) {
        return
      }
      area.post {
        if (area.isAttachedToWindow) {
          val scale = minOf(area.width.toFloat() / width, area.height.toFloat() / height)
          content.layoutParams = FrameLayout.LayoutParams((scale * width).toInt(), (scale * height).toInt(), Gravity.CENTER)
        }
      }
    }
    val controls = row()
      .apply {
        setBackgroundColor(0x90000000.toInt())
        pad(12, 10)
        this.isVisible = video
      }
    root.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    val wait = ProgressBar(host)
    root.addView(wait, FrameLayout.LayoutParams(42.dpi, 42.dpi, Gravity.CENTER))
    gesture = ZoomGesture(area, content) {
      if (video) {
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
        if (!video) {
          Glide.with(photo)
            .load(uri)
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
            setImageDrawable(glyph)
            this.contentDescription = getString(R.string.preview_play)
            press(radius = 24) {
              if (playback.isPlaying) {
                playback.pause()
              } else {
                if (Player.STATE_ENDED == playback.playbackState) {
                  playback.seekTo(0)
                }
                playback.play()
              }
            }
            pad(10, 10)
            this.scaleType = ImageView.ScaleType.FIT_CENTER
          }, 48.dpi, 48.dpi)
        val bar = controls.grow(SeekBar(host))
        val time = controls.put(label(size = 14, color = Color.WHITE))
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
