package io.github.kerynex.android.client

import android.content.Context
import io.github.kerynex.android.core.SecureStorage
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncStateStore @Inject constructor(
    @ApplicationContext context: Context,
    private val secureStorage: SecureStorage
) {
    private val prefs = context.getSharedPreferences("kerynex_sync_state", Context.MODE_PRIVATE)

    // The message database belongs to one login session. A new login always needs
    // a fresh baseline, even when two servers assign the same numeric user ID.
    fun getLocalSn(): Int {
        val session = secureStorage.notificationSession()
        if (session.isEmpty() || prefs.getString("session", null) != session) return 0
        return prefs.getInt("sn", 0)
    }

    fun setLocalSn(sn: Int) {
        val session = secureStorage.notificationSession()
        if (session.isEmpty()) return
        prefs.edit().clear().putString("session", session).putInt("sn", sn).apply()
    }

    fun clearCurrentUser() {
        prefs.edit().clear().apply()
    }
}
