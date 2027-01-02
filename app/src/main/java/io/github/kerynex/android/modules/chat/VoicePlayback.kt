package io.github.kerynex.android.modules.chat

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.github.kerynex.android.core.MessageContent
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class VoicePlayback(
  private val scope: CoroutineScope,
  private val resolve: suspend (String) -> String,
  private val prepare: () -> Boolean
) {
  private var active: Session? = null

  fun bind(view: VoiceMessageView, audio: MessageContent.Audio) {
    view.bind(audio.durationMs, audio.transcript,
      toggle = {
        val playing = active?.view === view
        stop()
        if (!playing && view.isAttachedToWindow && scope.isActive && prepare()) {
          val session = Session(this, view, audio)
          active = session
          session.job.start()
        }
      },
      seekStart = {
        sessionFor(view)
          ?.pauseForSeek()
      },
      seek = { position ->
        sessionFor(view)
          ?.seek(position)
      },
      detach = {
        if (active?.view === view) {
          stop()
        }
      }
    )
  }

  private fun sessionFor(view: VoiceMessageView) = active?.takeIf { it.view === view }

  fun stop() {
    val session = active ?: return
    session.finish(false)
    session.job.cancel()
  }

  // Each request owns its player. A late download cannot take over a newly selected bubble.
  private class Session(playback: VoicePlayback, target: VoiceMessageView, private val audio: MessageContent.Audio) {
    private val owner = java.lang.ref.WeakReference(playback)
    private val bubble = java.lang.ref.WeakReference(target)
    val view get() = bubble.get()
    private var player: ExoPlayer? = null
    private var seeking = false
    private var duration = audio.durationMs.coerceAtLeast(1)

    val job = playback.scope.launch(start = CoroutineStart.LAZY) {
      var failed = false
      val loading = launch {
        delay(140.milliseconds)
        view?.loading()
      }
      try {
        val uri = owner.get()?.resolve?.invoke(audio.fileId) ?: return@launch
        ensureActive()
        val attributes = AudioAttributes.Builder()
          .setUsage(C.USAGE_MEDIA)
          .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
          .build()
        val context = view?.context?.applicationContext ?: return@launch
        val voice = ExoPlayer.Builder(context)
          .setAudioAttributes(attributes, true)
          .setHandleAudioBecomingNoisy(true)
          .build()
        player = voice
        voice.setMediaItem(MediaItem.fromUri(uri))
        voice.prepare()
        voice.play()
        while (isActive) {
          if (null != voice.playerError) {
            failed = true
            break
          }
          if (Player.STATE_ENDED == voice.playbackState ||
            Player.PLAYBACK_SUPPRESSION_REASON_NONE != voice.playbackSuppressionReason ||
            !seeking && !voice.playWhenReady
          ) {
            break
          }
          if (!seeking && Player.STATE_READY == voice.playbackState) {
            loading.cancel()
            if (voice.duration in 1L..Int.MAX_VALUE.toLong()) {
              duration = voice.duration.toInt()
            }
            view?.playing(voice.currentPosition.toInt(), duration) ?: break
          }
          delay(80.milliseconds)
        }
      } catch (x: Throwable) {
        ensureActive()
        failed = true
      } finally {
        loading.cancel()
        finish(failed)
      }
    }

    fun pauseForSeek() {
      val voice = player ?: return
      seeking = true
      voice.pause()
    }

    fun seek(position: Int) {
      val voice = player ?: return
      if (position >= duration) {
        owner.get()?.stop()
        return
      }
      seeking = false
      voice.seekTo(maxOf(0L, position.toLong()))
      voice.play()
    }

    fun finish(failed: Boolean) {
      player?.release()
      player = null
      val playback = owner.get() ?: return
      if (playback.active !== this) return
      playback.active = null
      view?.reset(failed)
    }
  }
}
