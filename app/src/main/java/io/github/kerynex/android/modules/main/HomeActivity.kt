package io.github.kerynex.android.modules.main

import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.modules.conversations.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import java.time.ZoneId
import java.util.Locale

internal class HomeActivity : Page(Routes.MAIN) {
  private val tabs = listOf(R.string.tab_chats, R.string.tab_contacts, R.string.tab_discover, R.string.tab_me)
  private val icons = listOf(Glyph.CHATS, Glyph.CONTACTS, Glyph.DISCOVER, Glyph.ME)
  private var selected = 0
  private lateinit var pager: ViewPager2
  private lateinit var bar: LinearLayout
  private var profile: io.github.kerynex.android.modules.profile.ProfilePresenter? = null

  override fun body(): View = with(host) {
    pager = ViewPager2(host)
    bar = row()
    tabs.forEachIndexed { index, title ->
      bar.grow(label(getString(title), 12).center().apply {
        press { pager.setCurrentItem(index, true) }
        pad(4, 9)
        this.compoundDrawablePadding = dp(4)
      })
    }
    val pages = listOf(lazy { Chats().create() }, lazy { Contacts().create() }, lazy { Discover().create() }, lazy { Me().create() })
    pager.adapter = HomeAdapter(pages)
    pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
      override fun onPageSelected(position: Int) {
        currentFocus?.hideIme()
        select(position)
      }
    })
    select(0)
    column().apply {
      grow(pager)
      put(View(host).apply { setBackgroundColor(colors.outline) }, height = 1)
      put(bar)
    }
  }

  private fun select(position: Int) = with(host) {
    selected = position
    tabs.indices.forEach { index ->
      val ink = if (position == index) colors.primary else colors.onSurfaceVariant
      (bar.getChildAt(index) as TextView).run {
        isSelected = position == index
        setTextColor(ink)
        setCompoundDrawablesWithIntrinsicBounds(null, symbol(icons[index], ink), null, null)
      }
    }
  }

  override fun interceptBack(): Boolean {
    if (0 == selected) {
      return false
    }
    pager.setCurrentItem(0, true)
    return true
  }

  override fun onStart() {
    super.onStart()
    profile?.loadProfile()
  }

  private inner class Chats {
    fun create() = with(host) {
      val presenter = own(providers.conversationList.get())
      val status = label("", 13, colors.onSurfaceVariant).center()
      val list = items()
      val refresh = SwipeRefreshLayout(host).apply {
        setColorSchemeColors(colors.primary)
        setOnRefreshListener(presenter::refresh)
        addView(list)
      }
      watch(own(providers.connection.get()).connectionStatus) { value ->
        status.isVisible = ConnectionStatus.CONNECTED != value
        status.setText(when (value) {
          ConnectionStatus.CONNECTING   -> R.string.status_connecting
          ConnectionStatus.RECONNECTING -> R.string.status_reconnecting
          ConnectionStatus.DISCONNECTED -> R.string.status_disconnected
          else                          -> R.string.status_connected
        })
      }
      watch(presenter.uiState) { state ->
        refresh.isRefreshing = state.isPullRefreshing
        list.showRows(buildList {
          if (null != state.error) {
            add(ListRow("retry", state.error) { action(getString(R.string.conversations_refresh_failed), click = presenter::refresh) })
          }
          state.conversations.forEach { item ->
            add(ListRow(item.conversationId, item) { conversation(item) })
          }
          if (state.conversations.isEmpty()) {
            add(ListRow("empty", resolveConversationListPhase(state)) {
              when (resolveConversationListPhase(state)) {
                ConversationListPhase.LOADING -> label(getString(R.string.loading)).center()
                ConversationListPhase.ERROR   -> action(getString(R.string.retry), click = presenter::refresh)
                else                          -> entry(getString(R.string.conversations_empty), getString(R.string.conversations_empty_desc)) { open(Routes.searchRoute(Routes.SEARCH_TAB_USERS)) }
              }
            })
          } else if (state.hasMore) {
            add(ListRow("more", state.isLoadingMore to state.loadMoreFailed) {
              action(getString(when {
                state.isLoadingMore  -> R.string.conversations_loading_more
                state.loadMoreFailed -> R.string.conversations_load_more_retry
                else                 -> R.string.conversations_load_more
              }), click = presenter::loadMore)
            })
          }
        })
      }
      column().apply {
        put(top(getString(R.string.conversations_title), null,
          iconButton(Glyph.SEARCH, R.string.search_title) { open(Routes.searchRoute()) },
          iconButton(Glyph.ADD, R.string.create_group_title) { open(Routes.CREATE_GROUP) }))
        put(status)
        grow(refresh)
      }
    }

    private fun conversation(item: ConversationData) = with(host) {
      val title = item.displayTitle(host)
      val time = formatConversationTime(item.activityTime, System.currentTimeMillis(), ZoneId.systemDefault(), Locale.getDefault(), getString(R.string.conversations_yesterday))
      val end = column().apply {
        this.gravity = Gravity.END
        put(label(time, 12, colors.onSurfaceVariant), WRAP_CONTENT)
        if (0 < item.unreadCount) {
          val count = if (99 < item.unreadCount) "99+" else item.unreadCount.toString()
          put(label(count, 12, colors.onPrimary, true).center().apply {
            this.background = box(if (item.isMuted) colors.secondary else colors.primary, 18)
            this.minWidth = dp(21)
            pad(5, 3)
          }, WRAP_CONTENT, gap = 5)
        } else if (item.isMuted) {
          put(label(getString(R.string.conversations_muted), 11, colors.secondary), gap = 4)
        }
      }
      entry(title, item.localizedPreviewText(host), avatar(title, item.avatarUrl, 50), end) { open(Routes.chatRoute(item.conversationId)) }
    }
  }

  private inner class Contacts {
    fun create() = with(host) {
      val presenter = own(providers.contacts.get())
      val list = items()
      watch(presenter.uiState) { state ->
        list.showRows(buildList {
          add(ListRow("friends", Unit) { entry(getString(R.string.contacts_new_friends), getString(R.string.contacts_new_friends_desc)) { open(Routes.FRIEND_REQUESTS) } })
          add(ListRow("groups", state.groups.size) {
            entry(getString(R.string.contacts_group_chats), getString(R.string.contacts_group_count, state.groups.size)) { open(Routes.GROUP_CHATS) }
          })
          add(ListRow("section", Unit) { section(getString(R.string.contacts_section_contacts)) })
          if (state.contacts.isEmpty()) {
            add(ListRow("empty", state) {
              action(getString(if (state.isLoading) R.string.loading else R.string.contacts_empty), click = presenter::refresh)
            })
          }
          state.contacts.forEach { user ->
            add(ListRow(user.userId.toString(), user) {
              val title = user.displayName()
              entry(title, user.username, avatar(title, user.avatarUrl)) { contact(user.userId) }
            })
          }
        })
      }
      column().apply {
        put(top(getString(R.string.contacts_title), null,
          iconButton(Glyph.ADD, R.string.contacts_add_friend) { open(Routes.searchRoute(Routes.SEARCH_TAB_USERS)) }))
        grow(SwipeRefreshLayout(host).apply {
          addView(list)
          setOnRefreshListener {
            presenter.refresh()
            this.isRefreshing = false
          }
        })
      }
    }
  }

  private inner class Discover {
    fun create() = with(host) {
      val presenter = own(providers.agents.get())
      val list = items()
      watch(presenter.uiState) { state ->
        list.showRows(buildList {
          if (state.isLoading || null != state.error) {
            add(ListRow("status", state.error) { section(state.error ?: getString(R.string.loading)) })
          }
          fun group(title: Int, agents: List<AgentInfoData>) {
            if (agents.isEmpty()) {
              return
            }
            add(ListRow("header$title", title) { section(getString(title)) })
            agents.forEach { agent ->
              val mine = state.myAgents.any { it.userId == agent.userId }
              add(ListRow("$title-" + agent.userId, agent to mine) {
                val actions = row()
                if (agent.miniAppEnabled) {
                  actions.put(action(getString(R.string.agents_open_app)) { miniApp(agent.userId, agent.nickname, agent.miniAppPermissions, 0) })
                }
                if (!mine) {
                  actions.put(iconButton(Glyph.ADD, R.string.agents_add) { presenter.addAgent(agent.userId) })
                }
                entry(agent.nickname, agent.signature, avatar(agent.nickname, agent.avatarUrl), actions) { contact(agent.userId) }
              })
            }
          }
          if (state.searchQuery.isBlank()) {
            group(R.string.agents_my, state.myAgents)
            group(R.string.agents_featured, state.featuredAgents)
          } else {
            group(R.string.agents_search, state.searchResults)
          }
        })
      }
      column().apply {
        put(top(getString(R.string.agents_title)))
        put(field(R.string.agents_search).apply { doAfterTextChanged { presenter.search(it.toString()) } })
        grow(list)
      }
    }
  }

  private inner class Me {
    fun create() = with(host) {
      val presenter = own(providers.profile.get())
      profile = presenter
      val header = FrameLayout(host)
      watch(presenter.uiState) { state ->
        header.removeAllViews()
        val user = state.profile
        if (null != user) {
          header.addView(entry(user.nickname, listOf(user.username, user.signature).filter(String::isNotBlank).joinToString(" · "),
            avatar(user.nickname, user.avatarUrl, 70)) { open(Routes.EDIT_PROFILE) })
        } else {
          header.addView(action(state.error ?: getString(R.string.loading), click = presenter::loadProfile))
        }
      }
      column().apply {
        put(top(getString(R.string.tab_me)))
        put(header)
        put(entry(getString(R.string.edit_profile_title)) { open(Routes.EDIT_PROFILE) })
        put(entry(getString(R.string.settings_title)) { open(Routes.SETTINGS) })
        put(entry(getString(R.string.devices_title), getString(R.string.settings_devices_desc)) { open(Routes.DEVICES) })
        put(entry(getString(R.string.settings_about)) { open(Routes.ABOUT) })
      }
    }
  }
}
