package io.github.kerynex.android.base

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.kerynex.android.BuildConfig
import io.github.kerynex.android.core.CoreConfiguration

@Module
@InstallIn(SingletonComponent::class)
object CoreConfigurationModule {
  @Provides
  fun config() = CoreConfiguration(
    BuildConfig.KERYNEX_API_BASE_URL,
    BuildConfig.KERYNEX_WS_URL,
    BuildConfig.VERSION_NAME
  )
}
