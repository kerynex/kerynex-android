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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MessageSendScheduler @Inject constructor(
  @ApplicationContext context: Context,
  private val localDataStore: LocalDataStore,
  private val secure: SecureStorage
) {
  private val workManager = WorkManager.getInstance(context)
  private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

  // Leaving chat must not cancel the handoff from the optimistic bubble to WorkManager.
  fun persistAndEnqueue(message: LocalMessageData, thread: Long, draftVersion: Long) = writer.async {
    check(0 < message.senderId && message.senderId == secure.getUserId())
    localDataStore.upsertLocalMessage(message)
    try {
      enqueue(message.clientMessageId, message.conversationId.toLong(), thread, draftVersion)
    } catch (x: Throwable) {
      localDataStore.markLocalMessageFailed(message.clientMessageId)
      throw x
    }
  }

  fun enqueue(clientMessageId: Long) = enqueue(clientMessageId, 0, 0, 0)

  private fun enqueue(clientMessageId: Long, chat: Long, thread: Long, version: Long) {
    val data = Data.Builder()
      .putLong(MessageSendWorker.CLIENT_MESSAGE_ID, clientMessageId)
      .putLong("draft_chat", chat)
      .putLong("draft_thread", thread)
      .putLong("draft_version", version)
      .putInt("recipient_id", secure.getUserId())
      .putString("session", secure.notificationSession())
      .build()
    val constraints = Constraints.Builder()
      .setRequiredNetworkType(NetworkType.CONNECTED)
      .build()
    val request = OneTimeWorkRequestBuilder<MessageSendWorker>()
      .addTag(MESSAGE_SEND_WORK_TAG)
      .setInputData(data)
      .setConstraints(constraints)
      .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
      .build()
    workManager.enqueueUniqueWork(
      "kerynex_send_$clientMessageId",
      ExistingWorkPolicy.KEEP,
      request
    )
  }

  fun reschedulePending() {
    localDataStore.listPendingLocalMessageIds()
      .forEach(::enqueue)
  }

  fun cancelAll() {
    workManager.cancelAllWorkByTag(MESSAGE_SEND_WORK_TAG)
  }

  private companion object {
    const val MESSAGE_SEND_WORK_TAG = "kerynex_message_send"
  }
}
