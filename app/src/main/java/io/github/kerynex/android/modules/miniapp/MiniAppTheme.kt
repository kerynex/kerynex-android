package io.github.kerynex.android.modules.miniapp

import android.graphics.Color
import io.github.kerynex.android.modules.theme.Palette
import java.util.Locale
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

  private fun Int.toHex(): String =
    String.format(Locale.ROOT, "#%02X%02X%02X", Color.red(this), Color.green(this), Color.blue(this))
}
