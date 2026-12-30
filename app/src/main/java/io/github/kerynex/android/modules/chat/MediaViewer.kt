package io.github.kerynex.android.modules.chat

import android.app.AlertDialog
import android.content.Context
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.load
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.widgets.*

internal class MediaViewer(private val host: Context) {
  private var dialog: AlertDialog? = null

  fun play(url: String) {
    close()
    val player = ExoPlayer.Builder(host).build()
    val surface = PlayerView(host)
    surface.player = player
    dialog = AlertDialog.Builder(host).setView(surface).setNegativeButton(R.string.back, null).show().also {
      it.setOnDismissListener {
        surface.player = null
        player.release()
      }
    }
    player.run {
      setMediaItem(MediaItem.fromUri(url))
      prepare()
      play()
    }
  }

  fun image(url: String) {
    close()
    val photo = ImageView(host)
    photo.load(url)
    val detector = ScaleGestureDetector(host, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
      override fun onScale(detector: ScaleGestureDetector): Boolean {
        photo.run {
          scaleX = (scaleX * detector.scaleFactor).coerceIn(1f, 5f)
          scaleY = scaleX
        }
        return true
      }
    })
    var lastX = 0f
    var lastY = 0f
    photo.setOnTouchListener { view, event ->
      detector.onTouchEvent(event)
      if (MotionEvent.ACTION_MOVE == event.actionMasked && !detector.isInProgress) {
        val horizontal = view.width * (view.scaleX - 1f) / 2
        val vertical = view.height * (view.scaleY - 1f) / 2
        view.translationX = (view.translationX + event.x - lastX).coerceIn(-horizontal, horizontal)
        view.translationY = (view.translationY + event.y - lastY).coerceIn(-vertical, vertical)
      }
      lastX = event.x
      lastY = event.y
      true
    }
    dialog = AlertDialog.Builder(host).setView(photo).setNegativeButton(R.string.back, null).show()
    dialog?.window?.setLayout(MATCH_PARENT, MATCH_PARENT)
  }

  fun close() {
    dialog?.dismiss()
    dialog = null
  }
}
