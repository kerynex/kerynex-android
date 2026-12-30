package io.github.kerynex.android.modules.miniapp

import io.github.kerynex.android.modules.theme.Palette
import org.json.JSONObject

internal object MiniAppTheme {

  fun getThemeParams(colorScheme: Palette): String {
    val params = JSONObject()
      .apply {
        put("bg_color", colorScheme.surface.toHex())
        put("text_color", colorScheme.onSurface.toHex())
        put("hint_color", colorScheme.onSurfaceVariant.toHex())
        put("link_color", colorScheme.primary.toHex())
        put("button_color", colorScheme.primary.toHex())
        put("button_text_color", colorScheme.onPrimary.toHex())
        put("secondary_bg_color", colorScheme.surfaceVariant.toHex())
      }
    return params.toString()
  }

  private fun Int.toHex(): String {
    val argb = this
    return String.format("#%06X", 0xFFFFFF and argb)
  }
}
