package io.github.kerynex.android.core

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import io.github.kerynex.android.local.LocalDataStore
import io.github.kerynex.android.service.MessageSendWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MessageSendScheduler @Inject constructor(
    @ApplicationContext context: Context,
    private val localDataStore: LocalDataStore,
    private val secure: SecureStorage
) {
    private val workManager = WorkManager.getInstance(context)

    fun enqueue(clientMessageId: Long) {
        val request = OneTimeWorkRequestBuilder<MessageSendWorker>()
            .addTag(MESSAGE_SEND_WORK_TAG)
            .setInputData(Data.Builder().putLong(MessageSendWorker.CLIENT_MESSAGE_ID, clientMessageId)
                .putInt("recipient_id", secure.getUserId()).putString("session", secure.notificationSession()).build())
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(
            "kerynex_send_$clientMessageId",
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun reschedulePending() {
        localDataStore.listPendingLocalMessageIds().forEach(::enqueue)
    }

    fun cancelAll() {
        workManager.cancelAllWorkByTag(MESSAGE_SEND_WORK_TAG)
    }

    private companion object {
        const val MESSAGE_SEND_WORK_TAG = "kerynex_message_send"
    }
}
