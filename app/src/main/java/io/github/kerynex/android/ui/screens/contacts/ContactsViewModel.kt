package io.github.kerynex.android.ui.screens.contacts

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.GroupData
import io.github.kerynex.android.core.KerynexError
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.core.managers.GroupManager
import io.github.kerynex.android.data.repository.ContactRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.kerynex.android.core.ConnectionStatus
import javax.inject.Inject

data class ContactsUiState(
    val contacts: List<ContactData> = emptyList(),
    val groups: List<GroupData> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

@HiltViewModel
class ContactsViewModel @Inject constructor(
    private val contactManager: ContactManager,
    private val groupManager: GroupManager,
    private val contactRepository: ContactRepository,
    private val appEventBus: AppEventBus
) : ViewModel() {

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
            .launchIn(viewModelScope)
    }

    private fun observeUpdates() {
        // Sync invalidates cached contacts on acceptance and profile changes.
        appEventBus.contactsUpdated()
            .conflate()
            .onEach { refreshContacts() }
            .launchIn(viewModelScope)
        appEventBus.connectionStatus
            .filter { it == ConnectionStatus.CONNECTED }
            .onEach { loadDirectory() }
            .launchIn(viewModelScope)
        appEventBus.coldStartCompleted()
            .onEach { loadDirectory() }
            .launchIn(viewModelScope)
    }

    private suspend fun refreshContacts() = withContext(Dispatchers.IO) {
        _uiState.update { it.copy(isLoading = true, error = null) }
        try {
            contactManager.fetchContacts()
            _uiState.update { it.copy(isLoading = false, error = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!e.requiresRelogin()) {
                _uiState.update { it.copy(isLoading = false, error = e.message) }
            }
        }
    }

    private fun loadDirectory() {
        viewModelScope.launch { refreshContacts() }
        // Optional group support must not prevent access to friends or pending invitations.
        viewModelScope.launch(Dispatchers.IO) {
            try {
                groupManager.fetchGroups()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!e.requiresRelogin()) Log.w("Contacts", "Group directory unavailable")
            }
        }
    }

    fun refresh() {
        loadDirectory()
    }

    private fun Exception.requiresRelogin(): Boolean {
        if (!KerynexError.requiresRelogin(this)) return false
        appEventBus.emitForceLogout(message ?: "Authentication expired")
        return true
    }
}
