package io.github.kerynex.android.modules.groups

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.core.managers.GroupManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CreateGroupUiState(
  val contacts: List<ContactData> = emptyList(),
  val selectedIds: Set<Int> = emptySet(),
  val groupName: String = "",
  val isCreating: Boolean = false,
  val createdGroupId: Int? = null,
  val error: String? = null
)

class CreateGroupPresenter @Inject constructor(
  private val contactManager: ContactManager,
  private val groupManager: GroupManager
) : Presenter() {

  private val _uiState = MutableStateFlow(CreateGroupUiState())
  val uiState: StateFlow<CreateGroupUiState> = _uiState.asStateFlow()

  init {
    loadContacts()
  }

  private fun loadContacts() {
    scope.launch(Dispatchers.IO) {
      try {
        val contacts = contactManager.getContacts()
        _uiState.value = _uiState.value.copy(contacts = contacts)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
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
    if (state.groupName.isBlank() || 2 > state.selectedIds.size) {
      return
    }

    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isCreating = true, error = null)
      try {
        val groupId = groupManager.createGroup(state.groupName, state.selectedIds.toList())
        _uiState.value = _uiState.value.copy(isCreating = false, createdGroupId = groupId)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = _uiState.value.copy(isCreating = false, error = x.message)
      }
    }
  }
}
