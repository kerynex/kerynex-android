package io.github.kerynex.android.core

/** A local sign-in, independent of access token rotations. */
class NotificationSession(val owner: Int, val id: String) {
    fun matches(storage: SecureStorage): Boolean = synchronized(storage) {
        owner > 0 && id.isNotBlank() && storage.getUserId() == owner && storage.notificationSession() == id
    }

    companion object {
        fun current(storage: SecureStorage): NotificationSession? = synchronized(storage) {
            val owner = storage.getUserId()
            val id = storage.notificationSession()
            if (owner > 0 && id.isNotBlank()) NotificationSession(owner, id) else null
        }
    }
}
