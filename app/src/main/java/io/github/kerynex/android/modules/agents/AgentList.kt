package io.github.kerynex.android.modules.agents

import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.R
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.widgets.*

// Both surfaces expose the same actions, but each owns its list and scroll position.
internal class AgentList(
  private val host: LauncherActivity,
  private val presenter: AgentsPresenter,
  private val searching: Boolean,
  private val openChat: (Int) -> Unit
) {
  val list = host.items()
  private var previousQuery = ""

  private fun retry() {
    if (searching) {
      presenter.retrySearch()
    } else {
      presenter.retry()
    }
  }

  fun render(state: AgentsUiState) = with(host) {
    if (previousQuery != state.searchQuery) {
      previousQuery = state.searchQuery
      list.stopScroll()
      list.scrollToPosition(0)
    }
    if (searching && state.searchQuery.isBlank()) {
      list.emptyState(R.drawable.ic_ms_smart_toy, R.string.agents_search_hint)
      list.showLoading(false)
      list.showRows(emptyList())
      return@with
    }
    list.showLoading(state.isLoading && !state.hasContent)
    if (!state.hasContent && !state.isLoading) {
      when {
        state.failed -> list.emptyState(R.drawable.ic_ms_smart_toy, R.string.request_error, R.string.retry, action = ::retry)
        searching    -> list.emptyState(R.drawable.ic_ms_search_off, R.string.agents_search_empty)
        else         -> list.emptyState(R.drawable.ic_ms_smart_toy, R.string.agents_empty)
      }
    }
    list.showRows(buildList {
      if (state.failed && state.hasContent) {
        add(ListRow("retry", state.searchQuery) {
          entry(caption(R.string.request_error), suffix = action(caption(R.string.retry), click = ::retry))
        })
      }
      if (searching) {
        state.searchResults.forEach { add(agentRow(it, state)) }
      } else {
        fun group(title: Int, agents: List<DiscoverAgent>) {
          if (agents.isEmpty()) {
            return
          }
          add(ListRow("header$title", title) { section(caption(title)) })
          agents.forEach { add(agentRow(it, state, title)) }
        }
        group(R.string.agents_my, state.myAgents)
        group(R.string.agents_featured, state.featuredAgents)
      }
    })
  }

  private fun agentRow(agent: DiscoverAgent, state: AgentsUiState, section: Int = 0): ListRow {
    val id = agent.userId
    val operation = state.actionFor(id)
    return ListRow("$section-$id", agent to operation) {
      with(host) {
        val actions = row()
        agent.miniAppPermissions?.let { permissions ->
          actions.put(action(caption(R.string.agents_open_app)) {
            currentFocus?.hideIme()
            miniApp(id, agent.nickname, permissions, 0)
          })
        }
        when (operation) {
          AgentAction.MANAGE -> actions.put(iconButton(Glyph.MORE, R.string.agent_manage) {
            currentFocus?.hideIme()
            navigate(Routes.agentRoute(id))
          })
          AgentAction.ADD    -> actions.put(iconButton(Glyph.ADD, R.string.agents_add) { presenter.addAgent(id, searching) })
          AgentAction.ADDING -> actions.put(loadingIndicator(), 48.dpi, 48.dpi)
          AgentAction.NONE   -> Unit
        }
        val suffix = actions.takeIf { 0 < it.childCount }
        entry(agent.nickname, agent.signature, avatar(agent.nickname, agent.avatarURL), suffix) { openChat(id) }
      }
    }
  }
}
