package io.github.kerynex.android.modules.miniapp

import io.github.kerynex.android.modules.theme.Palette
import org.json.JSONObject

internal object MiniAppTheme {

  fun getThemeParams(colorScheme: Palette): String {
    val params = JSONObject()
      .apply {
        this.put("bg_color", colorScheme.surface.toHex())
        this.put("text_color", colorScheme.onSurface.toHex())
        this.put("hint_color", colorScheme.onSurfaceVariant.toHex())
        this.put("link_color", colorScheme.primary.toHex())
        this.put("button_color", colorScheme.primary.toHex())
        this.put("button_text_color", colorScheme.onPrimary.toHex())
        this.put("secondary_bg_color", colorScheme.surfaceVariant.toHex())
      }
    return params.toString()
  }

  private fun Int.toHex(): String {
    val argb = this
    return String.format("#%06X", 0xFFFFFF and argb)
  }
}
