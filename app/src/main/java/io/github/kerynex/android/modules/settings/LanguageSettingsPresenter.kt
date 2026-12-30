package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.util.LocaleManager
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LanguageSettingsPresenter @Inject constructor(
  private val localeManager: LocaleManager
) : Presenter() {

  val selectedLocale: StateFlow<String> = localeManager.selectedLocale.stateIn(
    scope = scope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = LocaleManager.SYSTEM
  )

  fun setLocale(tag: String) {
    scope.launch { localeManager.setLocale(tag) }
  }
}
