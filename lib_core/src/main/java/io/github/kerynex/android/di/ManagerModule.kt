package io.github.kerynex.android.di

import io.github.kerynex.android.core.CoreConfiguration
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.managers.AgentManager
import io.github.kerynex.android.core.managers.AuthManager
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.core.managers.ConversationManager
import io.github.kerynex.android.core.managers.GroupManager
import io.github.kerynex.android.core.managers.MediaManager
import io.github.kerynex.android.core.managers.MessageManager
import io.github.kerynex.android.core.managers.PushManager
import io.github.kerynex.android.core.managers.SearchManager
import io.github.kerynex.android.core.managers.SyncBridge
import io.github.kerynex.android.core.managers.UserManager
import io.github.kerynex.android.client.AgentApi
import io.github.kerynex.android.client.AuthApi
import io.github.kerynex.android.client.ContactApi
import io.github.kerynex.android.client.ConversationApi
import io.github.kerynex.android.client.GatewayClient
import io.github.kerynex.android.client.GroupApi
import io.github.kerynex.android.client.MediaApi
import io.github.kerynex.android.client.MessageApi
import io.github.kerynex.android.client.PushApi
import io.github.kerynex.android.client.SyncEngine
import io.github.kerynex.android.client.UserApi
import io.github.kerynex.android.local.LocalDataStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ManagerModule {

  @Provides
  @Singleton
  fun provideAuthManager(
    authApi: AuthApi,
    secureStorage: SecureStorage,
    defaults: CoreConfiguration
  ): AuthManager =
    AuthManager(authApi, secureStorage, defaults)

  @Provides
  @Singleton
  fun provideConversationManager(
    conversationApi: ConversationApi,
    localDataStore: LocalDataStore,
    notifications: io.github.kerynex.android.util.NotificationHelper
  ): ConversationManager =
    ConversationManager(conversationApi, localDataStore, notifications)

  @Provides
  @Singleton
  fun provideMessageManager(
    messageApi: MessageApi,
    localDataStore: LocalDataStore,
    secureStorage: SecureStorage
  ): MessageManager =
    MessageManager(messageApi, localDataStore, secureStorage)

  @Provides
  @Singleton
  fun provideContactManager(
    contactApi: ContactApi,
    localDataStore: LocalDataStore,
    secureStorage: SecureStorage
  ): ContactManager =
    ContactManager(contactApi, localDataStore, secureStorage)

  @Provides
  @Singleton
  fun provideGroupManager(
    groupApi: GroupApi,
    localDataStore: LocalDataStore
  ): GroupManager =
    GroupManager(groupApi, localDataStore)

  @Provides
  @Singleton
  fun provideMediaManager(
    mediaApi: MediaApi,
    localDataStore: LocalDataStore
  ): MediaManager =
    MediaManager(mediaApi, localDataStore)

  @Provides
  @Singleton
  fun provideAgentManager(
    agentApi: AgentApi,
    localDataStore: LocalDataStore,
    storage: SecureStorage,
    events: io.github.kerynex.android.core.AppEventBus
  ): AgentManager =
    AgentManager(agentApi, localDataStore, storage, events)

  @Provides
  @Singleton
  fun provideSearchManager(
    contactApi: ContactApi,
    localDataStore: LocalDataStore,
    storage: SecureStorage
  ): SearchManager =
    SearchManager(contactApi, localDataStore, storage)

  @Provides
  @Singleton
  fun provideUserManager(
    userApi: UserApi,
    localDataStore: LocalDataStore,
    secureStorage: SecureStorage
  ): UserManager =
    UserManager(userApi, localDataStore, secureStorage)

  @Provides
  @Singleton
  fun providePushManager(pushApi: PushApi): PushManager =
    PushManager(pushApi)

  @Provides
  @Singleton
  fun provideSyncBridge(
    gatewayClient: GatewayClient,
    syncEngine: SyncEngine
  ): SyncBridge =
    SyncBridge(gatewayClient, syncEngine)
}
