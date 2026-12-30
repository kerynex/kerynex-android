package io.github.kerynex.android.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.kerynex.android.core.SecureStorage
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val order = Mutex()
// Serialize final writes across page destruction, rapid re-entry and logout.
private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val Context.readingPositions by preferencesDataStore("chat_reading_positions")

internal data class ReadingPosition(val message: Long, val offset: Int) {
  init {
    require(0 < message)
  }

  companion object {
    fun parse(value: String?): ReadingPosition? {
      val id = value?.substringBefore(':')?.toLongOrNull()?.takeIf { 0 < it } ?: return null
      val offset = value.substringAfter(':', "").toIntOrNull() ?: return null
      return ReadingPosition(id, offset)
    }
  }
}

internal fun readingKey(server: String, account: Int, conversation: String) =
  server.length.toString() + ":$server:$account:$conversation"

@Singleton
class ReadingPositions @Inject constructor(
  @ApplicationContext private val context: Context,
  private val storage: SecureStorage
) {

  internal suspend fun key(id: String): String = withContext(Dispatchers.IO) {
    val login = storage.notificationSession()
    login + "/" + readingKey(storage.getApiBaseUrl().orEmpty(), storage.getUserId(), id)
  }

  internal suspend fun read(key: String): ReadingPosition? = order.withLock {
    ReadingPosition.parse(context.readingPositions.data.first()[stringPreferencesKey(key)])
  }

  internal fun save(key: String, position: ReadingPosition?) {
    writer.launch(start = CoroutineStart.UNDISPATCHED) {
      order.withLock {
        runCatching {
          val current = withContext(Dispatchers.IO) { storage.notificationSession() }
          if (key.substringBefore('/') != current) {
            return@runCatching
          }
          context.readingPositions.edit { values ->
            val field = stringPreferencesKey(key)
            if (null == position) {
              values.remove(field)
            } else {
              values[field] = position.message.toString() + ":" + position.offset
            }
          }
        }.onFailure { ensureActive() }
      }
    }
  }
}

internal fun Context.clearReadingPositions() {
  writer.launch(start = CoroutineStart.UNDISPATCHED) {
    order.withLock {
      runCatching { readingPositions.edit { it.clear() } }.onFailure { ensureActive() }
    }
  }
}
