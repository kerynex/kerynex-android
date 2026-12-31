package io.github.kerynex.android.client

import android.content.Context
import io.github.kerynex.android.core.SecureStorage
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncStateStore @Inject constructor(
  @ApplicationContext context: Context,
  private val secureStorage: SecureStorage,
  private val data: io.github.kerynex.android.local.LocalDataStore
) {
  private val prefs = context.getSharedPreferences("kerynex_sync_state", Context.MODE_PRIVATE)

  @Synchronized
  fun getLocalSn(): Int {
    val session = secureStorage.notificationSession()
    if (session.isEmpty()) {
      return 0
    }
    val checkpoint = data.checkpoint(session)
    if (null != checkpoint) {
      return checkpoint
    }
    if (session != prefs.getString("session", null)) {
      return 0
    }
    val sn = prefs.getInt("sn", 0)
    data.setCheckpoint(session, sn)
    prefs.edit()
      .clear()
      .apply()
    return sn
  }

  @Synchronized
  fun setLocalSn(sn: Int, expectedSession: String? = null) {
    val session = secureStorage.notificationSession()
    if (session.isNotEmpty() && (null == expectedSession || expectedSession == session)) {
      data.setCheckpoint(session, sn)
      prefs.edit()
        .clear()
        .apply()
    }
  }

  @Synchronized
  fun clearCurrentUser() {
    data.clearCheckpoint()
    prefs.edit()
      .clear()
      .apply()
  }
}
