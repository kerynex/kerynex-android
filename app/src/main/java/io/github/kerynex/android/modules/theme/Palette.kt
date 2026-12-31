package io.github.kerynex.android.modules.theme

import android.content.Context
import android.content.res.Configuration
import io.github.kerynex.android.R

internal class Palette private constructor(context: Context) {
  val primary = context.getColor(R.color.kx_primary)
  val onPrimary = context.getColor(R.color.kx_on_primary)
  val primaryContainer = context.getColor(R.color.kx_primary_container)
  val onPrimaryContainer = context.getColor(R.color.kx_on_primary_container)
  val secondary = context.getColor(R.color.kx_secondary)
  val onSecondary = context.getColor(R.color.kx_on_secondary)
  val secondaryContainer = context.getColor(R.color.kx_secondary_container)
  val onSecondaryContainer = context.getColor(R.color.kx_on_secondary_container)
  val tertiary = context.getColor(R.color.kx_tertiary)
  val onTertiary = context.getColor(R.color.kx_on_tertiary)
  val tertiaryContainer = context.getColor(R.color.kx_tertiary_container)
  val onTertiaryContainer = context.getColor(R.color.kx_on_tertiary_container)
  val background = context.getColor(R.color.kx_background)
  val onBackground = context.getColor(R.color.kx_on_background)
  val surface = context.getColor(R.color.kx_surface)
  val elevatedSurface = context.getColor(R.color.kx_elevated_surface)
  val searchSurface = context.getColor(R.color.kx_search_surface)
  val searchReveal = context.getColor(R.color.kx_search_reveal)
  val barShadow = context.getColor(R.color.kx_bar_shadow)
  val onSurface = context.getColor(R.color.kx_on_surface)
  val surfaceVariant = context.getColor(R.color.kx_surface_variant)
  val onSurfaceVariant = context.getColor(R.color.kx_on_surface_variant)
  val outline = context.getColor(R.color.kx_outline)
  val outlineVariant = context.getColor(R.color.kx_outline_variant)
  val error = context.getColor(R.color.kx_error)
  val onError = context.getColor(R.color.kx_on_error)
  val errorContainer = context.getColor(R.color.kx_error_container)
  val onErrorContainer = context.getColor(R.color.kx_on_error_container)
  val ripple = context.getColor(R.color.kx_ripple)
  val primaryDisabled = context.getColor(R.color.kx_primary_disabled)
  val onPrimaryDisabled = context.getColor(R.color.kx_on_primary_disabled)

  val white = context.getColor(R.color.kx_white)
  val black = context.getColor(R.color.kx_black)
  val transparent = context.getColor(R.color.kx_transparent)
  val avatarCameraTile = context.getColor(R.color.kx_avatar_camera_tile)
  val avatarShutter = context.getColor(R.color.kx_avatar_shutter)
  val avatarAlbumScrim = context.getColor(R.color.kx_avatar_album_scrim)
  val cropScrim = context.getColor(R.color.kx_crop_scrim)
  val cropHintText = context.getColor(R.color.kx_crop_hint_text)
  val cropHintBackground = context.getColor(R.color.kx_crop_hint_background)
  val scannerScrim = context.getColor(R.color.kx_scanner_scrim)
  val scannerHintBackground = context.getColor(R.color.kx_scanner_hint_background)

  val chatMediaControlsScrim = context.getColor(R.color.kx_chat_media_controls_scrim)
  val chatRecordingTrack = context.getColor(R.color.kx_chat_recording_track)
  val chatRecordingBackdrop = context.getColor(R.color.kx_chat_recording_backdrop)
  val chatSelectedRow = context.getColor(R.color.kx_chat_selected_row)
  val chatHighlight = context.getColor(R.color.kx_chat_highlight)

  companion object {
    // Cache only resolved color values. The activity and its resources can change independently.
    @Volatile private var day: Palette? = null
    @Volatile private var night: Palette? = null

    fun from(context: Context): Palette {
      return if (context.isNightMode) {
        night ?: Palette(context)
          .also { night = it }
      } else {
        day ?: Palette(context)
          .also { day = it }
      }
    }
  }
}

internal val Context.isNightMode: Boolean
  get() = Configuration.UI_MODE_NIGHT_YES == (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)

internal val Context.colors: Palette
  get() = Palette.from(this)
