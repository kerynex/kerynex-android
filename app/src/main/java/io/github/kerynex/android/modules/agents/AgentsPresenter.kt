package io.github.kerynex.android.modules.agents

import io.github.kerynex.android.R
import io.github.kerynex.android.base.Presenter
import io.github.kerynex.android.core.AccountType
import io.github.kerynex.android.core.AgentInfoData
import io.github.kerynex.android.core.AppEventBus
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.core.isDeleted
import io.github.kerynex.android.core.managers.AgentManager
import io.github.kerynex.android.core.managers.ContactManager
import io.github.kerynex.android.widgets.businessErrorResource
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class AgentAction { MANAGE, ADD, ADDING, NONE }

internal data class DiscoverAgent(
  val userId: Int,
  val nickname: String,
  val signature: String,
  val avatarURL: String,
  val miniAppPermissions: Int? = null
) {
  constructor(agent: AgentInfoData) : this(
    agent.userId,
    agent.nickname,
    agent.signature,
    agent.avatarURL,
    agent.miniAppPermissions.takeIf { agent.miniAppEnabled }
  )
}

internal data class AgentsUiState(
  val featuredAgents: List<DiscoverAgent> = emptyList(),
  val myAgents: List<DiscoverAgent> = emptyList(),
  val searchResults: List<DiscoverAgent> = emptyList(),
  val contactIds: Set<Int> = emptySet(),
  val adding: Set<Int> = emptySet(),
  val ownershipLoaded: Boolean = false,
  val searchQuery: String = "",
  val isLoading: Boolean = false,
  val failed: Boolean = false
) {
  fun actionFor(id: Int): AgentAction = when {
    myAgents.any { id == it.userId } -> AgentAction.MANAGE
    id in adding                     -> AgentAction.ADDING
    id in contactIds                 -> AgentAction.NONE
    !ownershipLoaded                 -> AgentAction.NONE
    else                             -> AgentAction.ADD
  }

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
  private val appEventBus: AppEventBus,
  storage: SecureStorage
) : Presenter() {

  private var catalog = AgentsUiState(isLoading = true)
  private val current = MutableStateFlow(catalog)
  private val adding = MutableStateFlow(emptySet<Int>())
  internal val uiState = combine(current, contactManager.observeContactIds(), adding) { state, contacts, busy ->
    state.copy(contactIds = contacts, adding = busy)
  }
    .stateIn(scope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), catalog)
  private var refreshJob: Job? = null
  private var searchJob: Job? = null
  private val login = scope.async(Dispatchers.IO) { NotificationSession.current(storage) }
  private val notices = Channel<Int>(Channel.BUFFERED)
  internal val contactNotices = notices.receiveAsFlow()

  init {
    loadAgents()
    appEventBus.agentsUpdated()
      .onEach {
        // A deleted agent can appear in both the catalog and the active search.
        val query = current.value.searchQuery
        catalog = AgentsUiState(isLoading = true)
        if (query.isNotBlank()) {
          search(query, immediate = true)
        }
        loadAgents()
      }
      .launchIn(scope)
  }

  // A background catalog refresh may finish after the user starts searching.
  private fun publishCatalog(state: AgentsUiState) {
    catalog = state
    val visible = current.value
    current.value = if (visible.searchQuery.isBlank()) {
      state
    } else {
      visible.copy(
        myAgents = state.myAgents,
        ownershipLoaded = state.ownershipLoaded,
        failed = visible.failed || (!state.ownershipLoaded && state.failed)
      )
    }
  }

  private fun loadAgents() {
    refreshJob?.cancel()
    publishCatalog(catalog.copy(isLoading = true, failed = false))
    refreshJob = scope.launch {
      var failed = false
      try {
        val featured = withContext(Dispatchers.IO) {
          agentManager.listFeaturedAgents()
            .filterNot { it.isDeleted }
            .map(::DiscoverAgent)
        }
        publishCatalog(catalog.copy(featuredAgents = featured))
      } catch (x: Throwable) {
        ensureActive()
        failed = true
      }
      try {
        val mine = withContext(Dispatchers.IO) {
          agentManager.listMyAgents()
            .filterNot { it.isDeleted }
            .map(::DiscoverAgent)
        }
        publishCatalog(catalog.copy(myAgents = mine, ownershipLoaded = true, isLoading = false, failed = failed))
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
      if (!catalog.ownershipLoaded) {
        loadAgents()
      }
      search(query, immediate = true)
    }
  }

  fun search(query: String, immediate: Boolean = false) {
    searchJob?.cancel()
    if (query.isBlank()) {
      current.value = catalog
      return
    }
    current.value = AgentsUiState(
      myAgents = catalog.myAgents,
      ownershipLoaded = catalog.ownershipLoaded,
      searchQuery = query,
      isLoading = true,
      failed = !catalog.ownershipLoaded && catalog.failed
    )
    searchJob = scope.launch {
      try {
        if (!immediate) {
          delay(250.milliseconds)
        }
        val matches = withContext(Dispatchers.IO) {
          val owner = checkNotNull(login.await())
          contactManager.searchUsers(query, AccountType.ACCOUNT_TYPE_AGENT, owner)
            .filter { AccountType.ACCOUNT_TYPE_AGENT == it.accountType }
            .distinctBy { it.userId }
        }
        // Search already returns public profiles. Let users act immediately while extra Mini App
        // details load only for matches the catalog has not supplied.
        val known = (catalog.featuredAgents + catalog.myAgents)
          .associateBy { it.userId }
        val rows = matches.map { result ->
          known[result.userId] ?: DiscoverAgent(
            result.userId, result.nickname.ifBlank { result.username }, result.signature, result.avatarURL
          )
        }
        current.value = current.value.copy(searchResults = rows, isLoading = false)
        for (match in matches) {
          if (match.userId in known) {
            continue
          }
          val details = try {
            withContext(Dispatchers.IO) { agentManager.getAgentInfo(match.userId) }
          } catch (x: Throwable) {
            ensureActive()
            null
          } ?: continue
          val visible = current.value
          if (details.isDeleted) {
            current.value = visible.copy(searchResults = visible.searchResults.filterNot { details.userId == it.userId })
          } else if (details.miniAppEnabled) {
            current.value = visible.copy(searchResults = visible.searchResults.map { agent ->
              if (details.userId == agent.userId) agent.copy(miniAppPermissions = details.miniAppPermissions) else agent
            })
          }
        }
      } catch (x: Throwable) {
        ensureActive()
        current.value = current.value.copy(isLoading = false, failed = true)
      }
    }
  }

  fun addAgent(agentUserId: Int) {
    val state = uiState.value
    val visible = if (state.searchQuery.isBlank()) state.featuredAgents else state.searchResults
    if (agentUserId in adding.value || AgentAction.ADD != state.actionFor(agentUserId) || visible.none { agentUserId == it.userId }) {
      return
    }
    adding.value += agentUserId
    scope.launch {
      try {
        val owner = checkNotNull(login.await())
        withContext(Dispatchers.IO) { contactManager.addContact(agentUserId, owner) }
        notices.send(R.string.search_agent_added)
      } catch (x: Throwable) {
        ensureActive()
        notices.send(x.businessErrorResource() ?: R.string.request_error)
      } finally {
        adding.value -= agentUserId
      }
    }
  }
}
