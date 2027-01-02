package io.github.kerynex.android.widgets

import io.github.kerynex.android.ktv.dpi
import android.content.Context
import android.widget.ImageButton
import io.github.kerynex.android.R
import io.github.kerynex.android.modules.theme.colors

internal enum class Glyph(val resource: Int) {
  BACK(R.drawable.ic_ms_arrow_back),
  SEARCH(R.drawable.ic_ms_search),
  CHATS(R.drawable.ic_ms_forum),
  PLAY(R.drawable.ic_ms_play_circle),
  CONTACTS(R.drawable.ic_ms_contacts),
  DISCOVER(R.drawable.ic_ms_explore),
  ME(R.drawable.ic_ms_person),
  ADD(R.drawable.ic_ms_add),
  SCAN(R.drawable.ic_ms_qr_code_scanner),
  ADD_FRIEND(R.drawable.ic_ms_person_add),
  CREATE_GROUP(R.drawable.ic_ms_groups),
  LIGHT_ON(R.drawable.ic_ms_flashlight_on),
  LIGHT_OFF(R.drawable.ic_ms_flashlight_off),
  EMOJI(R.drawable.ic_ms_sentiment_satisfied),
  KEYBOARD(R.drawable.ic_ms_keyboard),
  MIC(R.drawable.ic_ms_mic),
  SEND(R.drawable.ic_ms_send),
  ACCEPT(R.drawable.ic_request_accept),
  CLOSE(R.drawable.ic_ms_close),
  DOWN(R.drawable.ic_ms_keyboard_arrow_down),
  MORE(R.drawable.ic_ms_more_vert),
  DELETE(R.drawable.ic_delete),
  CAMERA(R.drawable.ic_ms_photo_camera),
  SWITCH_CAMERA(R.drawable.ic_ms_flip_camera_android),
  GALLERY(R.drawable.ic_ms_photo_library)
}

internal fun Context.symbol(icon: Glyph, ink: Int = colors.onSurface) =
  checkNotNull(getDrawable(icon.resource))
    .mutate()
    .apply { this.setTint(ink) }

internal fun Context.iconButton(icon: Glyph, description: Int, action: () -> Unit) = ImageButton(this)
  .apply {
    this.minimumWidth = 46.dpi
    this.minimumHeight = 46.dpi
    this.contentDescription = getString(description)
    this.setTag(R.id.localized_description, description)
    this.setImageDrawable(symbol(icon))
    this.press(radius = 24, action = action)
    this.pad(10, 10)
  }
