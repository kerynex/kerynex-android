package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppPreferences
import io.github.kerynex.android.core.AppSettings
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class NotificationSettingsPresenter @Inject constructor(
  private val appPreferences: AppPreferences
) : Presenter() {
  val settings: StateFlow<AppSettings> = appPreferences.settings.stateIn(
    scope = scope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = AppSettings()
  )

  fun setAlertsEnabled(enabled: Boolean) {
    scope.launch { appPreferences.setNotificationAlerts(enabled) }
  }

  fun setSoundEnabled(enabled: Boolean) {
    scope.launch { appPreferences.setNotificationSound(enabled) }
  }
  fun setPreview(enabled: Boolean) { scope.launch { appPreferences.setNotificationPreview(enabled) } }
  fun setFriends(enabled: Boolean) { scope.launch { appPreferences.setNotificationFriends(enabled) } }
  fun setReactions(enabled: Boolean) { scope.launch { appPreferences.setNotificationReactions(enabled) } }
}
