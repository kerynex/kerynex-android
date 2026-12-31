package io.github.kerynex.android.modules.groups

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.core.managers.GroupManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CreateGroupUiState(
  val contacts: List<ContactData> = emptyList(),
  val selectedIds: Set<Int> = emptySet(),
  val groupName: String = "",
  val isCreating: Boolean = false,
  val loadingContacts: Boolean = false,
  val contactsFailed: Boolean = false
)

class CreateGroupPresenter @Inject constructor(
  private val contactManager: ContactManager,
  private val groupManager: GroupManager
) : Presenter() {

  private val _uiState = MutableStateFlow(CreateGroupUiState())
  val uiState: StateFlow<CreateGroupUiState> = _uiState.asStateFlow()

  private val results = Channel<Int?>(Channel.BUFFERED)
  internal val creationResults = results.receiveAsFlow()

  init {
    loadContacts()
  }

  fun loadContacts() {
    if (_uiState.value.loadingContacts) {
      return
    }
    _uiState.value = _uiState.value.copy(loadingContacts = true, contactsFailed = false)
    scope.launch {
      try {
        val contacts = withContext(Dispatchers.IO) { contactManager.getContacts() }
        _uiState.value = _uiState.value.copy(contacts = contacts, loadingContacts = false)
      } catch (x: Throwable) {
        ensureActive()
        _uiState.value = _uiState.value.copy(loadingContacts = false, contactsFailed = true)
      }
    }
  }

  fun setGroupName(name: String) {
    _uiState.value = _uiState.value.copy(groupName = name)
  }

  fun toggleMember(userId: Int) {
    val current = _uiState.value.selectedIds
    _uiState.value = _uiState.value.copy(
      selectedIds = if (userId in current) current - userId else current + userId
    )
  }

  fun createGroup() {
    val state = _uiState.value
    if (state.isCreating || state.groupName.isBlank() || 2 > state.selectedIds.size) {
      return
    }
    _uiState.value = state.copy(isCreating = true)
    scope.launch {
      val group = try {
        withContext(Dispatchers.IO) {
          groupManager.createGroup(state.groupName, state.selectedIds.toList())
        }
      } catch (x: Throwable) {
        ensureActive()
        null
      }
      _uiState.value = _uiState.value.copy(isCreating = false)
      results.send(group)
    }
  }
}
