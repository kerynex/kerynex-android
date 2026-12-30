package io.github.kerynex.android.client

import android.os.Build
import com.api.v1.DeviceInput
import com.shared.v1.DeviceType
import io.github.kerynex.android.core.CoreConfiguration
import io.github.kerynex.android.core.SecureStorage
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeviceInfoFactory @Inject constructor(
  private val secureStorage: SecureStorage,
  private val defaults: CoreConfiguration
) {
  fun create(): DeviceInput {
    return DeviceInput.newBuilder()
      .setDeviceId(secureStorage.getDeviceId())
      .setDeviceType(DeviceType.DEVICE_TYPE_ANDROID)
      .setDeviceName(Build.DEVICE)
      .setDeviceModel(Build.MODEL)
      .setOsVersion("Android ${Build.VERSION.RELEASE}")
      .setAppVersion(defaults.version)
      .build()
  }
}
