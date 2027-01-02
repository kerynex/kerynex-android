package io.github.kerynex.android.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.kerynex.android.core.managers.MessageManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

class MessageSendWorker(
  appContext: Context,
  workerParameters: WorkerParameters
) : CoroutineWorker(appContext, workerParameters) {
  override suspend fun doWork(): Result {
    val clientMessageId = inputData.getLong(CLIENT_MESSAGE_ID, 0L)
    if (0L >= clientMessageId) {
      return Result.failure()
    }
    val dependencies = EntryPointAccessors.fromApplication(
      applicationContext,
      MessageSendWorkerDependencies::class.java
    )
    val recipient = inputData.getInt("recipient_id", 0)
    val session = inputData.getString("session")
      .orEmpty()
    if (!dependencies.notifications()
      .matchesSession(recipient, session)) {
      return Result.success()
    }
    val manager = dependencies.messageManager()
    return try {
      manager.retryLocalMessage(clientMessageId)
      // Clear only after delivery. A draft RPC failure must never resubmit the message.
      val version = inputData.getLong("draft_version", 0)
      if (version > 0 && dependencies.notifications().matchesSession(recipient, session)) {
        val owner = io.github.kerynex.android.core.NotificationSession(recipient, session)
        val chat = inputData.getLong("draft_chat", 0)
        val root = inputData.getLong("draft_thread", 0)
        try {
          val workspace = dependencies.workspace()
          val state = workspace.state(owner, chat, root)
          if (state.version == version) workspace.state(owner, chat, root, state.copy(text = ""))
        } catch (error: Exception) {
          if (error is kotlinx.coroutines.CancellationException) throw error
          android.util.Log.w("KerynexChat", "Could not clear synchronized draft")
        }
      }
      Result.success()
    } catch (x: Throwable) {
      when {
        x is kotlinx.coroutines.CancellationException -> throw x
        !manager.needsDelivery(clientMessageId)        -> Result.success()
        x is IllegalArgumentException                 -> Result.failure()
        else                                          -> Result.retry()
      }
    }
  }

  companion object {
    const val CLIENT_MESSAGE_ID = "client_message_id"
  }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MessageSendWorkerDependencies {
  fun workspace(): io.github.kerynex.android.client.WorkspaceApi
  fun messageManager(): MessageManager
  fun notifications(): io.github.kerynex.android.util.NotificationHelper
}
