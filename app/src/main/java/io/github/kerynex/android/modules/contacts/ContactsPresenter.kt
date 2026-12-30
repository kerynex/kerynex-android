package io.github.kerynex.android.modules.contacts

import android.util.Log
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.ConnectionStatus
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.GroupData
import io.github.kerynex.android.core.KerynexError
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.core.managers.GroupManager
import io.github.kerynex.android.data.repository.ContactRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ContactsUiState(
  val contacts: List<ContactData> = emptyList(),
  val groups: List<GroupData> = emptyList(),
  val isLoading: Boolean = false,
  val error: String? = null
)

class ContactsPresenter @Inject constructor(
  private val contactManager: ContactManager,
  private val groupManager: GroupManager,
  private val contactRepository: ContactRepository,
  private val appEventBus: AppEventBus
) : Presenter() {

  private val _uiState = MutableStateFlow(ContactsUiState())
  val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

  init {
    observeCache()
    loadDirectory()
    observeUpdates()
  }

  private fun observeCache() {
    combine(
      contactRepository.observeContacts(),
      groupManager.observeGroups()
    ) { contacts, groups -> contacts to groups }
      .onEach { (contacts, groups) ->
        _uiState.value = ContactsUiState(contacts = contacts, groups = groups)
      }
      .launchIn(scope)
  }

  private fun observeUpdates() {
    // Sync invalidates cached contacts on acceptance and profile changes.
    appEventBus.contactsUpdated()
      .conflate()
      .onEach { refreshContacts() }
      .launchIn(scope)
    appEventBus.connectionStatus
      .filter { ConnectionStatus.CONNECTED == it }
      .onEach { loadDirectory() }
      .launchIn(scope)
    appEventBus.coldStartCompleted()
      .onEach { loadDirectory() }
      .launchIn(scope)
  }

  private suspend fun refreshContacts() = withContext(Dispatchers.IO) {
    _uiState.update { it.copy(isLoading = true, error = null) }
    try {
      contactManager.fetchContacts()
      _uiState.update { it.copy(isLoading = false, error = null) }
    } catch (x: Throwable) {
      if (x is kotlinx.coroutines.CancellationException) {
        throw x
      }
      if (!x.requiresRelogin()) {
        _uiState.update { it.copy(isLoading = false, error = x.message) }
      }
    }
  }

  private fun loadDirectory() {
    scope.launch { refreshContacts() }
    // Optional group support must not prevent access to friends or pending invitations.
    scope.launch(Dispatchers.IO) {
      try {
        groupManager.fetchGroups()
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        if (!x.requiresRelogin()) {
          Log.w("Contacts", "Group directory unavailable")
        }
      }
    }
  }

  fun refresh() {
    loadDirectory()
  }

  private fun Throwable.requiresRelogin(): Boolean {
    if (this !is Exception) {
      return false
    }
    if (!KerynexError.requiresRelogin(this)) {
      return false
    }
    appEventBus.emitForceLogout(message ?: "Authentication expired")
    return true
  }
}
