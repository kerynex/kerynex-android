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
          val session = Session(view, audio)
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
  private inner class Session(val view: VoiceMessageView, private val audio: MessageContent.Audio) {
    private var player: ExoPlayer? = null
    private var seeking = false
    private var duration = audio.durationMs.coerceAtLeast(1)

    val job = scope.launch(start = CoroutineStart.LAZY) {
      var failed = false
      val loading = launch {
        delay(140.milliseconds)
        view.loading()
      }
      try {
        val uri = resolve(audio.fileId)
        ensureActive()
        val attributes = AudioAttributes.Builder()
          .setUsage(C.USAGE_MEDIA)
          .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
          .build()
        val voice = ExoPlayer.Builder(view.context.applicationContext)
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
            view.playing(voice.currentPosition.toInt(), duration)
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
        stop()
        return
      }
      seeking = false
      voice.seekTo(maxOf(0L, position.toLong()))
      voice.play()
    }

    fun finish(failed: Boolean) {
      if (active !== this) {
        return
      }
      active = null
      player?.release()
      player = null
      view.reset(failed)
    }
  }
}
