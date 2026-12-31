package io.github.kerynex.android.core

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.appPreferencesDataStore by preferencesDataStore(name = "kerynex_settings")

data class AppSettings(
  val localeTag: String = "system",
  val notificationAlerts: Boolean = true,
  val notificationSound: Boolean = true,
  val notificationPreview: Boolean = true,
  val notificationFriends: Boolean = true,
  val notificationReactions: Boolean = false,
  val introCompleted: Boolean = false,
  val nightMode: Boolean? = null
)

@Singleton
class AppPreferences @Inject constructor(
  @ApplicationContext private val context: Context
) {
  private companion object {
    val LastCacheSize = longPreferencesKey("last_cache_size")
    val LocaleTag = stringPreferencesKey("app_locale")
    val NightMode = booleanPreferencesKey("night_mode")
    val IntroCompleted = booleanPreferencesKey("intro_completed")
    val NotificationAlerts = booleanPreferencesKey("notification_alerts")
    val NotificationSound = booleanPreferencesKey("notification_sound")
    val NotificationPreview = booleanPreferencesKey("notification_preview")
    val NotificationFriends = booleanPreferencesKey("notification_friends")
    val NotificationReactions = booleanPreferencesKey("notification_reactions")
  }

  private val stored = context.appPreferencesDataStore.data
    .catch { error ->
      if (error is IOException) {
        emit(androidx.datastore.preferences.core.emptyPreferences())
      } else {
        throw error
      }
    }

  val lastCacheSize: Flow<Long?> = stored.map { it[LastCacheSize] }
    .distinctUntilChanged()

  suspend fun rememberCacheSize(bytes: Long) {
    context.appPreferencesDataStore.edit { it[LastCacheSize] = bytes }
  }

  val settings: Flow<AppSettings> = stored
    .map { preferences ->
      AppSettings(
        localeTag = preferences[LocaleTag] ?: "system",
        notificationAlerts = preferences[NotificationAlerts] ?: true,
        notificationSound = preferences[NotificationSound] ?: true,
        notificationPreview = preferences[NotificationPreview] ?: true,
        notificationFriends = preferences[NotificationFriends] ?: true,
        notificationReactions = preferences[NotificationReactions] ?: false,
        introCompleted = preferences[IntroCompleted] ?: false,
        nightMode = preferences[NightMode]
      )
    }
    .distinctUntilChanged()

  suspend fun setLocale(localeTag: String) {
    context.appPreferencesDataStore.edit { it[LocaleTag] = localeTag }
  }

  suspend fun setNotificationAlerts(enabled: Boolean) {
    context.appPreferencesDataStore.edit { it[NotificationAlerts] = enabled }
  }

  suspend fun setNotificationSound(enabled: Boolean) {
    context.appPreferencesDataStore.edit { it[NotificationSound] = enabled }
  }

  suspend fun currentSettings(): AppSettings = settings.first()

  suspend fun setNightMode(dark: Boolean?) {
    context.appPreferencesDataStore.edit { values ->
      if (null == dark) {
        values.remove(NightMode)
      } else {
        values[NightMode] = dark
      }
    }
  }

  suspend fun completeIntro() {
    context.appPreferencesDataStore.edit { it[IntroCompleted] = true }
  }

  suspend fun setNotificationPreview(enabled: Boolean) { context.appPreferencesDataStore.edit { it[NotificationPreview] = enabled } }
  suspend fun setNotificationFriends(enabled: Boolean) { context.appPreferencesDataStore.edit { it[NotificationFriends] = enabled } }
  suspend fun setNotificationReactions(enabled: Boolean) { context.appPreferencesDataStore.edit { it[NotificationReactions] = enabled } }
}
