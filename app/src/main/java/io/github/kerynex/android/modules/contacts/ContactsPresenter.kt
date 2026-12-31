package io.github.kerynex.android.modules.contacts

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.GroupData
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.core.managers.GroupManager
import javax.inject.Inject
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

class ContactsPresenter @Inject constructor(
  contactManager: ContactManager,
  groupManager: GroupManager,
  appEventBus: AppEventBus,
  storage: SecureStorage
) : Presenter() {
  private val directory = DirectoryRefresh(scope, appEventBus, storage)
  private val groupRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

  // Each flow is collected by the visible Home page. Only the badge is needed before the directory is opened.
  internal val pendingCount = combine(
    contactManager.observePendingCount(),
    directory.refreshes(directory.peopleUpdates, contactManager::refreshPendingRequests)
  ) { count, _ -> count }
    .distinctUntilChanged()

  internal val contacts: Flow<DirectoryState<ContactData>> = combine(
    contactManager.observeContacts(),
    directory.refreshes(directory.peopleUpdates, contactManager::fetchContacts)
  ) { items, phase -> DirectoryState(items, phase) }

  internal val groups: Flow<DirectoryState<GroupData>> = combine(
    groupManager.observeGroups(),
    directory.refreshes(groupRefresh) { groupManager.fetchGroups() }
  ) { items, phase -> DirectoryState(items, phase) }

  fun refreshContacts() {
    directory.refreshContacts()
  }

  fun refreshGroups() {
    groupRefresh.tryEmit(Unit)
  }
}
