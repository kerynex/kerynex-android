package io.github.kerynex.android.core.managers

import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.DeviceData
import io.github.kerynex.android.core.ProfileData
import io.github.kerynex.android.client.UserApi
import io.github.kerynex.android.local.LocalDataStore
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserManager @Inject constructor(
    private val userApi: UserApi,
    private val localDataStore: LocalDataStore
) {
    fun getCachedMyProfile(): ProfileData? = localDataStore.getMyProfile()

    suspend fun getMyProfile(): ProfileData? {
        return localDataStore.getMyProfile()
            ?: userApi.getMyProfile()
                .also { localDataStore.upsertMyProfile(it) }
    }

    suspend fun fetchProfile() {
        userApi.fetchProfile().also { localDataStore.upsertMyProfile(it) }
    }

    suspend fun updateProfile(nickname: String? = null, signature: String? = null, avatarUrl: String? = null) {
        userApi.updateProfile(nickname, signature, avatarUrl)
            .also { localDataStore.upsertMyProfile(it) }
    }

    suspend fun setUsername(username: String) {
        userApi.setUsername(username).also { localDataStore.upsertMyProfile(it) }
    }

    suspend fun resolveUsername(username: String): ContactData? {
        return localDataStore.getUserByUsername(username)
            ?: userApi.resolveUsername(username)
                ?.also { localDataStore.upsertUser(it) }
    }

    suspend fun batchGetUserInfo(userIds: List<Int>): List<ContactData> {
        if (userIds.isEmpty()) return emptyList()
        val cached = localDataStore.getUsers(userIds).associateBy { it.userId }
        val missingIds = userIds.distinct().filterNot { cached.containsKey(it) }
        val fetched = if (missingIds.isEmpty()) {
            emptyList()
        } else {
            userApi.batchGetUserInfo(missingIds)
                .also { localDataStore.upsertUsers(it) }
        }
        val fetchedById = fetched.associateBy { it.userId }
        return userIds.mapNotNull { userId -> cached[userId] ?: fetchedById[userId] }
    }

    suspend fun getAccountType(userId: Int): com.shared.v1.AccountType? = userApi.getAccountType(userId)

    suspend fun listDevices(): List<DeviceData> = userApi.listDevices()

    suspend fun removeDevice(deviceId: String, sessionId: String) = userApi.removeDevice(deviceId, sessionId)
}
