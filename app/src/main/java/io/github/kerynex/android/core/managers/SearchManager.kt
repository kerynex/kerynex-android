package io.github.kerynex.android.core.managers

import io.github.kerynex.android.client.ContactApi
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.MessageSearchResultData
import io.github.kerynex.android.local.LocalDataStore
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SearchManager @Inject constructor(
    private val contactApi: ContactApi,
    private val localDataStore: LocalDataStore
) {
    suspend fun searchUsers(query: String): List<ContactData> = contactApi.searchUsers(query)

    fun searchMessages(
        query: String,
        conversationId: String? = null,
        limit: Int = 30,
        offset: Int = 0
    ): List<MessageSearchResultData> =
        localDataStore.searchMessages(query, conversationId, limit, offset)

    fun rebuildSearchIndex(): Long = localDataStore.messageCount()
}
