package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.DeviceData
import io.github.kerynex.android.core.managers.UserManager
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DevicesUiState(
  val devices: List<DeviceData> = emptyList(),
  val isLoading: Boolean = false,
  val failed: Boolean = false
)

class DevicesPresenter @Inject constructor(
  private val userManager: UserManager
) : Presenter() {

  private val _uiState = MutableStateFlow(DevicesUiState())
  val uiState: StateFlow<DevicesUiState> = _uiState.asStateFlow()

  init {
    loadDevices()
  }

  fun loadDevices() = updateDevices(null)

  fun removeDevice(target: DeviceData) {
    if (target.isCurrent || target.sessionId.isBlank()) {
      return
    }
    if (_uiState.value.devices.singleOrNull { it.deviceId == target.deviceId } != target) {
      return
    }
    updateDevices(target)
  }

  private fun updateDevices(target: DeviceData?) {
    if (_uiState.value.isLoading) {
      return
    }
    _uiState.value = DevicesUiState(isLoading = true)
    scope.launch(Dispatchers.IO) {
      try {
        if (null != target) {
          userManager.removeDevice(target.deviceId, target.sessionId)
        }
        _uiState.value = DevicesUiState(devices = userManager.listDevices())
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = DevicesUiState(failed = true)
      }
    }
  }
}
