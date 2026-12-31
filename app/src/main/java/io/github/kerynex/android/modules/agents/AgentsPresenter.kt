package io.github.kerynex.android.modules.agents

import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AgentInfoData
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.managers.AgentManager
import io.github.kerynex.android.core.managers.ContactManager
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AgentsUiState(
  val featuredAgents: List<AgentInfoData> = emptyList(),
  val myAgents: List<AgentInfoData> = emptyList(),
  val searchResults: List<AgentInfoData> = emptyList(),
  val searchQuery: String = "",
  val isLoading: Boolean = false,
  val failed: Boolean = false
) {
  val hasContent: Boolean
    get() = if (searchQuery.isBlank()) {
      myAgents.isNotEmpty() || featuredAgents.isNotEmpty()
    } else {
      searchResults.isNotEmpty()
    }
}

class AgentsPresenter @Inject constructor(
  private val agentManager: AgentManager,
  private val contactManager: ContactManager,
  private val appEventBus: AppEventBus
) : Presenter() {

  private var catalog = AgentsUiState(isLoading = true)
  private val current = MutableStateFlow(catalog)
  val uiState: StateFlow<AgentsUiState> = current.asStateFlow()
  private var refreshJob: Job? = null
  private var searchJob: Job? = null

  init {
    loadAgents()
    appEventBus.agentsUpdated()
      .onEach { loadAgents() }
      .launchIn(scope)
  }

  // A background catalog refresh may finish after the user starts searching.
  private fun publishCatalog(state: AgentsUiState) {
    catalog = state
    val visible = current.value
    current.value = if (visible.searchQuery.isBlank()) {
      state
    } else {
      visible.copy(myAgents = state.myAgents)
    }
  }

  private fun loadAgents() {
    refreshJob?.cancel()
    publishCatalog(catalog.copy(isLoading = true, failed = false))
    refreshJob = scope.launch {
      var failed = false
      try {
        val featured = withContext(Dispatchers.IO) { agentManager.listFeaturedAgents() }
        publishCatalog(catalog.copy(featuredAgents = featured))
      } catch (x: Throwable) {
        ensureActive()
        failed = true
      }
      try {
        val mine = withContext(Dispatchers.IO) { agentManager.listMyAgents() }
        publishCatalog(catalog.copy(myAgents = mine, isLoading = false, failed = failed))
      } catch (x: Throwable) {
        ensureActive()
        publishCatalog(catalog.copy(isLoading = false, failed = true))
      }
    }
  }

  fun retry() {
    val query = current.value.searchQuery
    if (query.isBlank()) {
      loadAgents()
    } else {
      search(query, immediate = true)
    }
  }

  fun search(query: String, immediate: Boolean = false) {
    searchJob?.cancel()
    if (query.isBlank()) {
      current.value = catalog
      return
    }
    current.value = AgentsUiState(myAgents = catalog.myAgents, searchQuery = query, isLoading = true)
    searchJob = scope.launch {
      try {
        if (!immediate) {
          delay(250.milliseconds)
        }
        val agents = withContext(Dispatchers.IO) {
          contactManager.searchUsers(query)
            .mapNotNull {
              ensureActive()
              agentManager.getAgentInfo(it.userId)
            }
        }
        current.value = current.value.copy(searchResults = agents, isLoading = false)
      } catch (x: Throwable) {
        ensureActive()
        current.value = current.value.copy(isLoading = false, failed = true)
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
