package io.github.kerynex.android.ui.screens.main

import androidx.lifecycle.ViewModel
import io.github.kerynex.android.core.AppEventBus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import io.github.kerynex.android.core.ConnectionStatus
import javax.inject.Inject

@HiltViewModel
class ConnectionViewModel @Inject constructor(
    appEventBus: AppEventBus
) : ViewModel() {

    val connectionStatus: StateFlow<ConnectionStatus> = appEventBus.connectionStatus
}
