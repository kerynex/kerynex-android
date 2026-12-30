package io.github.kerynex.android.core.managers

import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.DeviceData
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.ProfileData
import io.github.kerynex.android.core.SecureStorage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import io.github.kerynex.android.client.UserApi
import io.github.kerynex.android.local.LocalDataStore
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserManager @Inject constructor(
  private val userApi: UserApi,
  private val localDataStore: LocalDataStore,
  private val storage: SecureStorage
) {
  fun getCachedMyProfile(): ProfileData? = localDataStore.getMyProfile()

  suspend fun getMyProfile(): ProfileData? {
    return localDataStore.getMyProfile()
      ?: userApi.getMyProfile()
        .also { localDataStore.upsertMyProfile(it) }
  }

  suspend fun fetchProfile() {
    userApi.fetchProfile()
      .also { localDataStore.upsertMyProfile(it) }
  }

  suspend fun updateProfile(nickname: String? = null, signature: String? = null, avatarURL: String? = null) {
    userApi.updateProfile(nickname, signature, avatarURL)
      .also { localDataStore.upsertMyProfile(it) }
  }

  suspend fun setUsername(username: String) {
    userApi.setUsername(username)
      .also { localDataStore.upsertMyProfile(it) }
  }

  suspend fun resolveUsername(username: String): ContactData? {
    return localDataStore.getUserByUsername(username)
      ?: userApi.resolveUsername(username)
        ?.also { localDataStore.upsertUser(it) }
  }

  fun getCachedPublicProfile(userId: Int): ContactData? = localDataStore.getPublicProfile(userId)

  suspend fun refreshPublicProfile(userId: Int): ContactData {
    val session = checkNotNull(NotificationSession.current(storage))
    val user = userApi.batchGetUserInfo(listOf(userId))
      .single { it.userId == userId }
    currentCoroutineContext()
      .ensureActive()
    return synchronized(storage) {
      check(session.matches(storage))
      localDataStore.upsertUser(user)
      localDataStore.getPublicProfile(userId) ?: user
    }
  }

  suspend fun batchGetUserInfo(userIds: List<Int>): List<ContactData> {
    if (userIds.isEmpty()) return emptyList()
    val cached = localDataStore.getUsers(userIds)
      .associateBy { it.userId }
    val missingIds = userIds.distinct()
      .filterNot { cached.containsKey(it) }
    val fetched = if (missingIds.isEmpty()) {
      emptyList()
    } else {
      userApi.batchGetUserInfo(missingIds)
        .also { localDataStore.upsertUsers(it) }
    }
    val fetchedById = fetched.associateBy { it.userId }
    return userIds.mapNotNull { userId -> cached[userId] ?: fetchedById[userId] }
  }

  suspend fun getAccountType(userId: Int): io.github.kerynex.android.core.AccountType? = userApi.getAccountType(userId)
    ?.let { io.github.kerynex.android.core.AccountType.forNumber(it.number) }

  suspend fun listDevices(): List<DeviceData> = userApi.listDevices()

  suspend fun removeDevice(deviceId: String, sessionId: String) = userApi.removeDevice(deviceId, sessionId)
}
