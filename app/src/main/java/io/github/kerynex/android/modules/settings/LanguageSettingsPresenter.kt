package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.R
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.util.LocaleManager
import javax.inject.Inject

internal val languageOptions = listOf(
  LocaleManager.SYSTEM to R.string.language_system,
  "en" to R.string.language_en,
  "zh-CN" to R.string.language_zh
)

internal fun languageName(tag: String) = languageOptions.firstOrNull { it.first == tag }?.second ?: R.string.language_system

class LanguageSettingsPresenter @Inject constructor(
  private val localeManager: LocaleManager
) : Presenter() {
  val selectedLocale = localeManager.selectedLocale

  // This request belongs to the application, since the picker has already left the stack.
  internal fun applyAfterReturn(tag: String) = localeManager.select(tag)
}
