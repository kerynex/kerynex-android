package io.github.kerynex.android.util

import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.kerynex.android.core.AppPreferences
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Singleton
class LocaleManager @Inject constructor(
  private val appPreferences: AppPreferences,
  @ApplicationContext private val context: Context
) {
  companion object {
    const val SYSTEM = "system"
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val changes = Mutex()
  private val platformSelection = MutableStateFlow(SYSTEM)
  private val savedLocale = appPreferences.settings.map { it.localeTag }
    .distinctUntilChanged()

  val selectedLocale: Flow<String> =
    if (Build.VERSION.SDK_INT >= 33) platformSelection else savedLocale

  @get:RequiresApi(33)
  private val platform get() = checkNotNull(context.getSystemService(android.app.LocaleManager::class.java))

  fun refreshSelection() {
    if (Build.VERSION.SDK_INT >= 33) {
      platformSelection.value = platform.applicationLocales.toLanguageTags()
        .ifEmpty { SYSTEM }
    }
  }

  internal fun select(tag: String) = scope.async {
    try {
      setLocale(tag)
      true
    } catch (x: Throwable) {
      ensureActive()
      false
    }
  }

  suspend fun setLocale(localeTag: String) = withContext(Dispatchers.Main.immediate) {
    changes.withLock {
      if (Build.VERSION.SDK_INT < 33) {
        appPreferences.setLocale(localeTag)
      }
      applyLocale(localeTag)
    }
  }

  private fun applyLocale(localeTag: String) {
    val tags = if (localeTag == SYSTEM) "" else localeTag
    if (Build.VERSION.SDK_INT >= 33) {
      platform.applicationLocales = LocaleList.forLanguageTags(tags)
      refreshSelection()
    } else {
      AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tags))
    }
  }

  fun restoreLocale() {
    scope.launch {
      changes.withLock {
        refreshSelection()
        val saved = savedLocale.first()
        if (saved == SYSTEM) return@withLock
        if (Build.VERSION.SDK_INT < 33) {
          applyLocale(saved)
        } else {
          // Migrate once. Subsequent selections belong to Android's app settings.
          if (platform.applicationLocales.isEmpty) applyLocale(saved)
          appPreferences.setLocale(SYSTEM)
          refreshSelection()
        }
      }
    }
  }
}
