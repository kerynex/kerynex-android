package io.github.kerynex.android.modules.main

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.ConnectionStatus
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

class ConnectionPresenter @Inject constructor(
  appEventBus: AppEventBus
) : Presenter() {

  val connectionStatus: StateFlow<ConnectionStatus> = appEventBus.connectionStatus
}
