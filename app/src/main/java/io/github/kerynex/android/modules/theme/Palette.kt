package io.github.kerynex.android.modules.theme

import android.content.Context
import android.content.res.Configuration

internal class Palette(dark: Boolean) {
  val primary = if (dark) 0xFFB99BFF.toInt() else 0xFF7638E6.toInt()
  val onPrimary = if (dark) 0xFF21084A.toInt() else 0xFFFFFFFF.toInt()
  val primaryContainer = if (dark) 0xFF30204F.toInt() else 0xFFF0E9FF.toInt()
  val onPrimaryContainer = if (dark) 0xFFECE2FF.toInt() else 0xFF351272.toInt()
  val secondary = if (dark) 0xFFA3A3A3.toInt() else 0xFF64748B.toInt()
  val onSecondary = if (dark) 0xFF0A0A0A.toInt() else 0xFFFFFFFF.toInt()
  val secondaryContainer = if (dark) 0xFF262626.toInt() else 0xFFF1F5F9.toInt()
  val onSecondaryContainer = if (dark) 0xFFE5E5E5.toInt() else 0xFF334155.toInt()
  val tertiary = if (dark) 0xFF67E0E6.toInt() else 0xFF06B6D4.toInt()
  val onTertiary = if (dark) 0xFF062F36.toInt() else 0xFFFFFFFF.toInt()
  val tertiaryContainer = if (dark) 0xFF12373D.toInt() else 0xFFE0F7FA.toInt()
  val onTertiaryContainer = if (dark) 0xFFCCFBF1.toInt() else 0xFF164E63.toInt()
  val background = if (dark) 0xFF0A0A0A.toInt() else 0xFFFFFFFF.toInt()
  val onBackground = if (dark) 0xFFFAFAFA.toInt() else 0xFF0A0A0A.toInt()
  val surface = if (dark) 0xFF141414.toInt() else 0xFFFFFFFF.toInt()
  val onSurface = if (dark) 0xFFFAFAFA.toInt() else 0xFF0A0A0A.toInt()
  val surfaceVariant = if (dark) 0xFF262626.toInt() else 0xFFF5F5F5.toInt()
  val onSurfaceVariant = if (dark) 0xFFA3A3A3.toInt() else 0xFF737373.toInt()
  val outline = if (dark) 0xFF262626.toInt() else 0xFFE5E5E5.toInt()
  val outlineVariant = if (dark) 0xFF3A3A3A.toInt() else 0xFFF1F5F9.toInt()
  val error = if (dark) 0xFFF87171.toInt() else 0xFFEF4444.toInt()
  val onError = if (dark) 0xFF450A0A.toInt() else 0xFFFFFFFF.toInt()
  val errorContainer = if (dark) 0xFF3F1212.toInt() else 0xFFFEE2E2.toInt()
  val onErrorContainer = if (dark) 0xFFFECACA.toInt() else 0xFF991B1B.toInt()
}

private val day = Palette(false)
private val night = Palette(true)

internal val Context.colors: Palette
  get() = if (Configuration.UI_MODE_NIGHT_YES == (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)) night else day
