package io.github.kerynex.android.modules.chat

import android.Manifest
import android.net.Uri
import android.text.InputType
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.chat.recording.EmojiKeyboardDrawable
import io.github.kerynex.android.modules.chat.recording.HoldToRecord
import io.github.kerynex.android.modules.chat.recording.RecordModeDrawable
import io.github.kerynex.android.modules.chat.recording.RecordOverlay
import io.github.kerynex.android.modules.chat.recording.RecordingCamera
import io.github.kerynex.android.modules.chat.recording.RecordingDraft
import io.github.kerynex.android.modules.chat.recording.SendDrawable
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class ChatComposer(
  private val host: LauncherActivity,
  private val presenter: ChatPresenter,
  private val media: MediaViewer,
  private val stopVoicePlayback: () -> Unit,
  private val permission: (String, (Boolean) -> Unit) -> Unit,
  private val attachMedia: () -> Unit,
  private val sendText: () -> Unit,
  private val onSend: () -> Unit
) {
  var closeKeyboard: () -> Unit = {}
  private val scope = MainScope()
  private val colors = host.colors
  private val size = 48.dpi
  private val mode = RecordModeDrawable(24.dpi, colors.onSurfaceVariant)
  private val face = EmojiKeyboardDrawable(24.dpi, colors.onSurfaceVariant)
  private val action = SendDrawable(mode, 40.dpi, colors.primary, colors.onPrimary)
  private var allowMedia = false
  private var editing = false
  private var uploading = false
  private var visible = false
  private var pendingUploadResult: Boolean? = null
  private var draft: RecordingDraft? = null
  private var player: ExoPlayer? = null
  private var elapsed = 0L

  val layers = FrameLayout(host)
  private val overlay = lazy(LazyThreadSafetyMode.NONE) {
    RecordOverlay(host)
      .also { layers.addView(it, MATCH_PARENT, MATCH_PARENT) }
  }
  private val camera = lazy(LazyThreadSafetyMode.NONE) {
    RecordingCamera(host)
      .also { layers.addView(it.root, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
  }

  private fun button(icon: Int, description: Int, click: () -> Unit) = ImageButton(host)
    .apply {
      this.setImageResource(icon)
      this.setColorFilter(colors.onSurfaceVariant)
      this.describe(description)
      this.setPadding(0, 0, 0, 0)
      this.scaleType = ImageView.ScaleType.CENTER
      this.press(radius = 24, action = click)
    }

  private fun View.describe(description: Int) {
    setTag(R.id.localized_description, description)
    contentDescription = host.getString(description)
  }

  val emoji: ImageButton = button(Glyph.EMOJI.resource, R.string.chat_emoji) {}
    .apply {
      this.clearColorFilter()
      this.setImageDrawable(face)
    }
  val input: EditText = AppCompatEditText(host)
    .apply {
      this.background = null
      this.textSize = 16f
      this.setHint(R.string.chat_placeholder)
      this.setTag(R.id.localized_hint, R.string.chat_placeholder)
      this.setTextColor(colors.onSurface)
      this.setHintTextColor(colors.onSurfaceVariant)
      this.setPadding(4.dpi, 8.dpi, 4.dpi, 8.dpi)
      this.gravity = Gravity.CENTER_VERTICAL or Gravity.START
      this.minHeight = size
      this.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
      this.setHorizontallyScrolling(false)
      this.maxLines = (resources.configuration.screenHeightDp.dpi / 4 / lineHeight.coerceAtLeast(1)).coerceIn(1, 5)
      this.imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION or EditorInfo.IME_FLAG_NO_EXTRACT_UI
    }
  private val attach = button(R.drawable.ic_ms_attach_file, R.string.chat_add_attachment) {
    if (allowMedia && !uploading && !recording) {
      attachMedia()
    }
  }
  private val send: ImageButton = button(Glyph.SEND.resource, R.string.chat_send, ::submit)
    .apply {
      this.clearColorFilter()
      this.setImageDrawable(action)
      this.foreground = background
      this.background = null
    }
  private val discard = button(Glyph.CLOSE.resource, R.string.voice_cancel, ::cancelRecording)
  private val review = button(R.drawable.ic_ms_stop_circle, R.string.rec_review, ::reviewRecording)
  private val photo = ImageView(host)
    .apply {
      this.scaleType = ImageView.ScaleType.CENTER_CROP
      this.background = host.box(colors.surface, 12)
      this.clipToOutline = true
    }
  private val thumbnail = FrameLayout(host)
    .apply {
      this.addView(photo, FrameLayout.LayoutParams(36.dpi, 36.dpi, Gravity.CENTER))
      this.describe(R.string.rec_preview_video)
      this.press(action = ::preview)
    }
  private val label = host.label(color = colors.primary)
    .apply {
      this.minimumHeight = size
      this.gravity = Gravity.CENTER_VERTICAL
      this.setPaddingRelative(8.dpi, 0, 0, 0)
      this.setOnClickListener { this@ChatComposer.preview() }
    }
  private val bar = host.row()
    .apply {
      this.isBaselineAligned = false
      this.gravity = Gravity.BOTTOM
      this.elevation = 2.dpf
      this.background = host.box(colors.surfaceVariant)
      this.addView(emoji, size, size)
      this.grow(input)
      this.addView(attach, size, size)
      this.addView(thumbnail, size, size)
      this.grow(label)
      this.addView(review, size, size)
      this.addView(discard, size, size)
      this.addView(send, size, size)
    }
  val root: View = host.column()
    .apply {
      this.clipToPadding = false
      val params = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
      params.setMargins(12.dpi, 4.dpi, 12.dpi, 8.dpi)
      this.addView(bar, params)
    }
  private val record = HoldToRecord(send, overlay, camera, host, ::canRecord, ::requestPermission, ::captured)
    .apply {
      this.onStart = {
        stopVoicePlayback()
        this@ChatComposer.elapsed = 0L
        positionLayers()
      }
      this.onMode = ::updateMode
      this.onClock = { duration ->
        if (elapsed / 1000L != duration / 1000L) {
          this@ChatComposer.elapsed = duration
          updateLabel()
        }
      }
      this.bind()
    }
  val recording: Boolean get() = record.active || record.tracking || record.finishing

  init {
    root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
      if (record.active) {
        positionLayers()
      }
    }
    updateMode()
  }

  // Anchor to the actual bar so an open IME or emoji tray does not change gesture coordinates.
  private fun positionLayers() {
    val location = IntArray(2)
    root.getLocationInWindow(location)
    val bottom = location[1] + root.height
    layers.getLocationInWindow(location)
    val offset = (location[1] + layers.height - bottom).coerceAtLeast(0)
    overlay.value.translationY = -offset.toFloat()
    if (record.video) {
      camera.value.root.updateLayoutParams<FrameLayout.LayoutParams> {
        bottomMargin = offset + root.height
      }
    }
  }

  private fun requestPermission(video: Boolean) {
    permission(Manifest.permission.RECORD_AUDIO) audio@{ audioGranted ->
      if (!scope.isActive || !allowMedia) {
        return@audio
      }
      if (!audioGranted) {
        notice(R.string.voice_permission_denied)
      } else if (video) {
        permission(Manifest.permission.CAMERA) { granted ->
          notice(if (granted) R.string.rec_video_hold else R.string.rec_camera_permission)
        }
      } else {
        notice(R.string.rec_audio_hold)
      }
    }
  }

  private fun notice(message: Int) {
    if (!visible || !scope.isActive) {
      return
    }
    Toast.makeText(host, message, Toast.LENGTH_SHORT)
      .show()
  }

  private fun canRecord() = allowMedia && !editing && !uploading && null == draft && input.text.isBlank()

  fun refresh(allowMedia: Boolean, editing: Boolean = false) {
    this.allowMedia = allowMedia
    this.editing = editing
    if (recording && !canRecord()) {
      record.cancel()
    }
    updateMode()
  }

  private fun updateMode() {
    val holding = record.active && !record.locked && !record.finishing
    val composing = !record.locked && !record.finishing && null == draft
    // Android must still deliver the original ACTION_UP after a long press or lock.
    bar.alpha = if (holding) 0f else 1f
    bar.keepScreenOn = record.active
    emoji.isVisible = composing
    input.isVisible = composing
    attach.isVisible = composing && allowMedia && !editing
    attach.isEnabled = !uploading && !record.active
    review.isVisible = record.locked && !record.finishing
    discard.isVisible = !composing && !record.finishing && !uploading
    thumbnail.isVisible = draft?.video ?: false
    thumbnail.isEnabled = !uploading
    label.isVisible = !composing
    label.isClickable = null != draft && !uploading
    label.isFocusable = label.isClickable
    updateLabel()
    val idle = !record.active && canRecord()
    val enabled = when {
      record.active -> !record.finishing
      null != draft -> allowMedia && !uploading
      idle          -> true
      else          -> input.text.isNotBlank() && !uploading
    }
    record.allowHandsFree(idle)
    send.let {
      it.isEnabled = enabled
      it.alpha = if (enabled) 1f else 0.38f
      mode.setVideo(record.video, idle && it.isShown)
      action.transition.change(!idle, it.isShown && it.isLaidOut)
      val description = when {
        !idle        -> R.string.chat_send
        record.video -> R.string.rec_video_hold
        else         -> R.string.rec_audio_hold
      }
      it.describe(description)
    }
  }

  private fun updateLabel() {
    if (!label.isVisible) {
      return
    }
    val item = draft
    val playing = player?.playWhenReady ?: false
    val description = when {
      record.finishing -> R.string.rec_finishing
      uploading        -> R.string.chat_send_state_sending
      null == item     -> R.string.rec_elapsed
      playing          -> R.string.rec_pause
      else             -> R.string.rec_play
    }
    val seconds = (item?.durationMs?.toLong() ?: elapsed) / 1000L
    label.text = host.getString(description, DateUtils.formatElapsedTime(seconds))
  }

  private fun submit() {
    when {
      record.locked -> record.finish(true)
      recording     -> return
      null != draft -> sendRecording()
      canRecord()   -> record.switchMode()
      !uploading    -> sendText()
    }
  }

  private fun reviewRecording() {
    record.finish(false)
  }

  private fun cancelRecording() {
    if (recording) {
      record.cancel()
    } else if (!uploading) {
      clearDraft()
      updateMode()
    }
  }

  private fun captured(item: RecordingDraft, send: Boolean) {
    draft = item
    if (!send) {
      closeKeyboard()
    }
    if (item.video) {
      photo.tag = item.file.name
      Glide.with(photo)
        .load(item.file)
        .diskCacheStrategy(DiskCacheStrategy.NONE)
        .skipMemoryCache(true)
        .disallowHardwareConfig()
        .centerCrop()
        .into(photo)
    }
    if (send) {
      sendRecording()
    }
  }

  private fun sendRecording() {
    val item = draft ?: return
    if (uploading || !allowMedia || recording) {
      return
    }
    releasePlayer()
    onSend()
    uploading = true
    updateMode()
    scope.launch {
      val sent = try {
        presenter.sendRecording(item, host.storage)
      } catch (x: Throwable) {
        false
      }
      if (!isActive || draft !== item) {
        return@launch
      }
      uploading = false
      if (sent) {
        clearDraft()
      }
      pendingUploadResult = sent
      deliverUploadResult()
    }
  }

  private fun deliverUploadResult() {
    if (!visible) {
      return
    }
    updateMode()
    val sent = pendingUploadResult ?: return
    pendingUploadResult = null
    if (!sent) {
      notice(R.string.rec_upload_failed)
    }
  }

  fun prepareVoicePlayback(): Boolean {
    if (!visible || recording) {
      return false
    }
    releasePlayer()
    return true
  }

  private fun preview() {
    val item = draft ?: return
    if (uploading) {
      return
    }
    stopVoicePlayback()
    if (item.video) {
      media.show(photo, true) {
        Uri.fromFile(item.file)
          .toString()
      }
      return
    }
    val current = player
    if (null != current) {
      current.playWhenReady = !current.playWhenReady
      updateLabel()
      return
    }
    try {
      val voice = ExoPlayer.Builder(host.applicationContext)
        .build()
      player = voice
      voice.addListener(object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
          if (Player.STATE_ENDED == playbackState && player === voice) {
            releasePlayer()
          }
        }

        override fun onPlayerError(error: PlaybackException) {
          if (player === voice) {
            releasePlayer()
            notice(R.string.preview_error)
          }
        }
      })
      voice.setMediaItem(MediaItem.fromUri(Uri.fromFile(item.file)))
      voice.prepare()
      voice.play()
      updateLabel()
    } catch (x: Throwable) {
      releasePlayer()
      notice(R.string.preview_error)
    }
  }

  private fun releasePlayer() {
    val current = player ?: return
    player = null
    current.release()
    updateLabel()
  }

  private fun clearDraft() {
    releasePlayer()
    val item = draft ?: return
    draft = null
    if (item.video) {
      Glide.with(host.applicationContext)
        .clear(photo)
      photo.tag = null
      photo.setImageDrawable(null)
    }
    item.discard()
  }

  fun consumeBack(): Boolean {
    if (!recording) {
      return false
    }
    record.cancel()
    return true
  }

  fun start() {
    visible = true
    deliverUploadResult()
  }

  fun stop() {
    visible = false
    record.cancel()
    releasePlayer()
  }

  fun destroy() {
    visible = false
    pendingUploadResult = null
    scope.cancel()
    record.close()
    clearDraft()
    face.transition.finish()
    action.transition.finish()
    mode.jumpToCurrentState()
  }
}
