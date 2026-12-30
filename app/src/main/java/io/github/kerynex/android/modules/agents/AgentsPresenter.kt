package io.github.kerynex.android.modules.agents

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AgentInfoData
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.managers.AgentManager
import io.github.kerynex.android.core.managers.ContactManager
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

data class AgentsUiState(
  val featuredAgents: List<AgentInfoData> = emptyList(),
  val myAgents: List<AgentInfoData> = emptyList(),
  val searchResults: List<AgentInfoData> = emptyList(),
  val searchQuery: String = "",
  val isLoading: Boolean = false,
  val error: String? = null
)

class AgentsPresenter @Inject constructor(
  private val agentManager: AgentManager,
  private val contactManager: ContactManager,
  private val appEventBus: AppEventBus
) : Presenter() {

  private val _uiState = MutableStateFlow(AgentsUiState())
  val uiState: StateFlow<AgentsUiState> = _uiState.asStateFlow()

  init {
    loadAgents()
    observeAgentUpdates()
  }

  private fun loadAgents() {
    scope.launch(Dispatchers.IO) {
      _uiState.value = _uiState.value.copy(isLoading = true)
      try {
        val featured = agentManager.listFeaturedAgents()
        val mine = agentManager.listMyAgents()
        _uiState.value = AgentsUiState(featuredAgents = featured, myAgents = mine)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
        _uiState.value = AgentsUiState(error = x.message)
      }
    }
  }

  private fun observeAgentUpdates() {
    appEventBus.agentsUpdated()
      .onEach { loadAgents() }
      .launchIn(scope)
  }

  fun search(query: String) {
    _uiState.value = _uiState.value.copy(searchQuery = query)
    if (query.isBlank()) {
      _uiState.value = _uiState.value.copy(searchResults = emptyList())
      return
    }
    scope.launch(Dispatchers.IO) {
      try {
        val results = contactManager.searchUsers(query)
        val agentResults = results.map { contact ->
          val info = agentManager.getAgentInfo(contact.userId)
          info
        }
          .filterNotNull()
        _uiState.value = _uiState.value.copy(searchResults = agentResults)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
      }
    }
  }

  fun addAgent(agentUserId: Int) {
    scope.launch(Dispatchers.IO) {
      try {
        contactManager.addContact(agentUserId)
      } catch (x: Throwable) {
        if (x is kotlinx.coroutines.CancellationException) {
          throw x
        }
      }
    }
  }
}
