package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.DeviceData
import io.github.kerynex.android.core.managers.UserManager
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DevicesUiState(
  val devices: List<DeviceData> = emptyList(),
  val isLoading: Boolean = false,
  val failed: Boolean = false,
  val removingSession: String? = null
) {
  val showProgress get() = isLoading && devices.isEmpty()

  fun canRemove(target: DeviceData): Boolean {
    if (isLoading || failed || target.isCurrent || target.sessionId.isBlank()) {
      return false
    }
    return devices.singleOrNull { it.deviceId == target.deviceId } == target
  }
}

class DevicesPresenter @Inject constructor(
  private val users: Provider<UserManager>
) : Presenter() {

  private val _uiState = MutableStateFlow(DevicesUiState())
  val uiState: StateFlow<DevicesUiState> = _uiState.asStateFlow()

  init {
    loadDevices()
  }

  fun loadDevices() = updateDevices(null)

  fun removeDevice(target: DeviceData) {
    if (_uiState.value.canRemove(target)) {
      updateDevices(target)
    }
  }

  private fun updateDevices(target: DeviceData?) {
    val previous = _uiState.value
    if (previous.isLoading) {
      return
    }
    _uiState.value = previous.copy(isLoading = true, failed = false, removingSession = target?.sessionId)
    scope.launch(Dispatchers.IO) {
      var retained = previous.devices
      try {
        val userManager = users.get()
        if (null != target) {
          userManager.removeDevice(target.deviceId, target.sessionId)
          // A failed refresh must not bring back a session that was already revoked.
          retained = retained - target
        }
        val devices = userManager.listDevices()
        ensureActive()
        _uiState.value = DevicesUiState(devices)
      } catch (x: Throwable) {
        ensureActive()
        _uiState.value = DevicesUiState(retained, failed = true)
      }
    }
  }
}
