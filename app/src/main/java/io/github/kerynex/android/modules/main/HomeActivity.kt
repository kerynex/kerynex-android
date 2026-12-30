package io.github.kerynex.android.modules.main

import io.github.kerynex.android.ktv.dpi
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.kerynex.android.modules.chat.ChatActivity
import io.github.kerynex.android.modules.chat.openLink
import io.github.kerynex.android.modules.miniapp.QrScannerActivity
import android.view.Gravity
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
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
import io.github.kerynex.android.modules.profile.UserProfileActivity
import io.github.kerynex.android.modules.search.MessageSearchHeader
import io.github.kerynex.android.modules.search.SearchActivity
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import java.time.ZoneId
import java.util.Locale

internal class HomeActivity : BaseActivity(Routes.MAIN) {
  private val tabs = listOf(R.string.tab_chats, R.string.tab_contacts, R.string.tab_discover, R.string.tab_me)
  private val icons = listOf(Glyph.CHATS, Glyph.CONTACTS, Glyph.DISCOVER, Glyph.ME)
  private var selected = 0
  private lateinit var stage: FrameLayout
  private var menu: FloatingMenu? = null
  private var searchHeader: MessageSearchHeader? = null
  private lateinit var pager: ViewPager2
  private lateinit var bar: LinearLayout
  private var profile: io.github.kerynex.android.modules.profile.ProfilePresenter? = null

  override fun onCreateView(): View = with(host) {
    stage = FrameLayout(host)
    pager = ViewPager2(host)
    bar = row()
    tabs.forEachIndexed { index, title ->
      bar.grow(label(caption(title), 12)
        .center()
        .apply {
          press { switchTo(index) }
          setCompoundDrawablesWithIntrinsicBounds(null, symbol(icons[index]), null, null)
          pad(4, 10)
          this.compoundDrawablePadding = 4.dpi
        })
    }
    val pages = listOf(
      lazy {
        Chats()
          .create()
      },
      lazy {
        Contacts()
          .create()
      },
      lazy {
        Discover()
          .create()
      },
      lazy {
        Me()
          .create()
      }
    )
    pager.adapter = HomeAdapter(pages)
    pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
      override fun onPageSelected(position: Int) {
        currentFocus?.hideIme()
        selected = position
        tabs.indices.forEach { bar.getChildAt(it).isSelected = it == position }
      }

      override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
        tint(position + positionOffset)
      }
    })
    tint(0f)
    val content = column()
      .apply {
        grow(pager)
        put(View(host)
          .apply { setBackgroundColor(colors.outline) }, height = 1)
        put(bar)
      }
    stage.addView(content, -1, -1)
    stage
  }

  private fun switchTo(index: Int) {
    val slide = 1 == abs(index - pager.currentItem)
    pager.setCurrentItem(index, slide)
    if (!slide) {
      tint(index.toFloat())
    }
  }

  private fun tint(position: Float) = with(host) {
    tabs.indices.forEach { index ->
      val weight = (1f - abs(index - position)).coerceIn(0f, 1f)
      val ink = ColorUtils.blendARGB(colors.onSurfaceVariant, colors.primary, weight)
      (bar.getChildAt(index) as TextView).run {
        setTextColor(ink)
        compoundDrawables[1]?.setTint(ink)
      }
    }
  }

  override fun interceptBack(): Boolean {
    if (menu?.collapse() ?: false) {
      return true
    }
    if (0 == selected) {
      return false
    }
    switchTo(0)
    return true
  }

  override fun onStart() {
    // Back may skip the shared transition when animations have been disabled.
    searchHeader?.setExpansion(0f)
    super.onStart()
    profile?.loadProfile()
  }

  override fun onStop() {
    menu?.reset()
    super.onStop()
  }

  private fun scan() {
    val intent = Intent(host, QrScannerActivity::class.java)
      .putExtra(QrScannerActivity.EXTRA_FROM_HOME, true)
    host.launch(this, intent) { result ->
      val value = result?.getStringExtra(QrScannerActivity.RESULT_QR_DATA) ?: return@launch
      showScanResult(value)
    }
  }

  private fun showScanResult(value: String) {
    val builder = AlertDialog.Builder(host)
      .setTitle(R.string.qr_result)
      .setMessage(value)
      .setNegativeButton(R.string.cancel, null)
      .setNeutralButton(R.string.chat_action_copy) { _, _ ->
        val clipboard = host.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(host.getString(R.string.qr_result), value))
      }
    val link = safeWebLink(value)
    val uri = Uri.parse(value)
    if (null != link) {
      builder.setPositiveButton(R.string.qr_open) { _, _ -> host.openLink(link) }
    } else if ("kerynex" == uri.scheme && "miniapp" == uri.host && uri.pathSegments.isNotEmpty()) {
      builder.setPositiveButton(R.string.qr_open) { _, _ -> host.openMiniAppLink(uri) }
    }
    show(builder)
  }

  private inner class Chats {
    private val rows = RowsAdapter()

    fun create() = with(host) {
      val presenter = own(providers.conversationList.get())
      val status = label(size = 14, color = colors.onSurfaceVariant)
        .center()
      val list = items()
        .apply { this.adapter = rows }
      val refresh = SwipeRefreshLayout(host)
        .apply {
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
        if (state.conversations.isEmpty()) {
          val loading = ConversationListPhase.LOADING == resolveConversationListPhase(state)
          val error = ConversationListPhase.ERROR == resolveConversationListPhase(state)
          list.emptyState(R.drawable.ic_ms_forum,
            if (error) R.string.conversations_refresh_failed else if (loading) R.string.loading else R.string.conversations_empty,
            if (error) R.string.retry else if (loading) 0 else R.string.conversations_empty_desc) {
            if (error) {
              presenter.refresh()
            } else if (!loading) {
              open(Routes.searchRoute(Routes.SEARCH_TAB_USERS))
            }
          }
        }
        rows.submitRows(buildList {
          if (null != state.error && state.conversations.isNotEmpty()) {
            add(ListRow("retry", state.error) { action(caption(R.string.conversations_refresh_failed), click = presenter::refresh) })
          }
          state.conversations.forEach { item ->
            add(ListRow(item.conversationId, item) { conversation(item, list) })
          }
          if (state.conversations.isNotEmpty() && state.hasMore) {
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
      val header = MessageSearchHeader(host)
      searchHeader = header
      header.pill.press(colors.surfaceVariant, 30) {
        presentActivity(SearchActivity(usersFirst = false, source = header))
      }
      list.setPadding(0, 0, 0, 88.dpi)
      column()
        .apply {
          put(header.root)
          put(status)
          grow(FrameLayout(host)
            .apply {
              addView(refresh)
              menu = FloatingMenu(stage, this, list, ::scan) { open(Routes.CREATE_GROUP) }
            })
        }
    }

    private fun conversation(item: ConversationData, list: RecyclerListView) = with(host) {
      val title = item.displayTitle(host)
      val time = formatConversationTime(item.activityTime, System.currentTimeMillis(), ZoneId.systemDefault(), Locale.getDefault(), getString(R.string.conversations_yesterday))
      val end = column()
        .apply {
          this.gravity = Gravity.END
          put(label(time, 12, colors.onSurfaceVariant), WRAP_CONTENT)
          if (0 < item.unreadCount) {
            val count = if (99 < item.unreadCount) getString(R.string.unread_overflow) else item.unreadCount.toString()
            put(label(count, 12, colors.onPrimary, true)
              .center()
              .apply {
                this.background = box(if (item.isMuted) colors.secondary else colors.primary, 18)
                this.minWidth = 22.dpi
                pad(6, 4)
              }, WRAP_CONTENT, gap = 4)
          } else if (item.isMuted) {
            put(label(caption(R.string.conversations_muted), 12, colors.secondary), gap = 4)
          }
        }
      val conversationId = item.conversationId
      entry(title, item.localizedPreviewText(host), avatar(title, item.avatarURL, 50), end)
        .apply {
          this.tag = conversationId
          press {
            // Start with the title and avatar already on screen while the local chat opens.
            val chat = ChatActivity(conversationId, 0L, title, item.avatarURL)
              .apply {
                this.originReady = { rows.ready(list) }
                this.origin = { rows.attachedRow(list, conversationId) }
              }
            presentActivity(chat, this)
          }
        }
    }
  }

  private inner class Contacts {
    fun create() = with(host) {
      val presenter = own(providers.contacts.get())
      val rows = RowsAdapter()
      val list = items()
        .apply { this.adapter = rows }
      watch(presenter.uiState) { state ->
        rows.submitRows(buildList {
          add(ListRow("friends", Unit) { entry(caption(R.string.contacts_new_friends), getString(R.string.contacts_new_friends_desc)) { open(Routes.FRIEND_REQUESTS) } })
          add(ListRow("groups", state.groups.size) {
            entry(caption(R.string.contacts_group_chats), getString(R.string.contacts_group_count, state.groups.size)) { open(Routes.GROUP_CHATS) }
          })
          add(ListRow("section", Unit) { section(caption(R.string.contacts_section_contacts)) })
          if (state.contacts.isEmpty()) {
            list.emptyState(R.drawable.ic_ms_contacts,
              if (state.isLoading) R.string.loading else R.string.contacts_empty,
              if (state.isLoading) 0 else R.string.contacts_empty_desc, 3, presenter::refresh)
          }
          state.contacts.forEach { user ->
            add(contactProfileRow(user, list, rows, ::presentActivity))
          }
        })
      }
      column()
        .apply {
          put(top(caption(R.string.contacts_title), null,
            iconButton(Glyph.ADD, R.string.contacts_add_friend) { open(Routes.searchRoute(Routes.SEARCH_TAB_USERS)) }))
          grow(SwipeRefreshLayout(host)
            .apply {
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
      list.emptyState(R.drawable.ic_ms_smart_toy, R.string.agents_empty)
      watch(presenter.uiState) { state ->
        list.showRows(buildList {
          if (state.isLoading || null != state.error) {
            add(ListRow("status", state.error) { section(getString(if (null != state.error) R.string.request_error else R.string.loading)) })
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
                  actions.put(action(caption(R.string.agents_open_app)) { miniApp(agent.userId, agent.nickname, agent.miniAppPermissions, 0) })
                }
                if (!mine) {
                  actions.put(iconButton(Glyph.ADD, R.string.agents_add) { presenter.addAgent(agent.userId) })
                }
                entry(agent.nickname, agent.signature, avatar(agent.nickname, agent.avatarURL), actions) { contact(agent.userId) }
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
      column()
        .apply {
          put(top(caption(R.string.agents_title)))
          put(field(R.string.agents_search)
            .apply { doAfterTextChanged { presenter.search(it.toString()) } })
            .layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
              .apply {
                this.marginStart = 16.dpi
                this.marginEnd = 16.dpi
              }
          grow(list)
        }
    }
  }

  private inner class Me {
    fun create() = with(host) {
      val presenter = own(providers.profile.get())
      profile = presenter
      val header = FrameLayout(host)
      val face = FrameLayout(host)
      val name = label(size = 16, bold = true)
        .single()
      val details = label(size = 14, color = colors.onSurfaceVariant)
        .single()
      fun edit() {
        open(Routes.EDIT_PROFILE) { face }
      }
      val account = row()
        .apply {
          press(action = ::edit)
          pad(16, 10)
          put(face, 70.dpi, 70.dpi)
          grow(column()
            .apply {
              setPaddingRelative(12.dpi, 0, 8.dpi, 0)
              put(name)
              put(details, gap = 4)
            })
        }
      var avatarKey: Pair<String?, String>? = null
      watch(presenter.uiState) { state ->
        val user = state.profile
        if (null == user) {
          if (null == account.parent) {
            header.removeAllViews()
            header.addView(action(getString(if (null != state.error) R.string.request_error else R.string.loading), click = presenter::loadProfile))
          }
          return@watch
        }
        if (null == account.parent) {
          header.removeAllViews()
          header.addView(account)
        }
        name.text = user.nickname
        details.text = listOf(user.username, user.signature)
          .filter(String::isNotBlank)
          .joinToString(getString(R.string.details_separator))
        details.isVisible = details.text.isNotBlank()
        val key = user.nickname.takeIf { user.avatarURL.isBlank() } to user.avatarURL
        if (avatarKey != key) {
          avatarKey = key
          face.removeAllViews()
          face.addView(avatar(user.nickname, user.avatarURL, 70), MATCH_PARENT, MATCH_PARENT)
        }
      }
      column()
        .apply {
          put(top(caption(R.string.tab_me)))
          put(header)
          grow(items()
            .apply {
              showRows(listOf(
                ListRow(Routes.EDIT_PROFILE, Unit) { entry(caption(R.string.edit_profile_title)) { edit() } },
                ListRow(Routes.SETTINGS, Unit) { entry(caption(R.string.settings_title)) { open(Routes.SETTINGS) } },
                ListRow(Routes.DEVICES, Unit) {
                  entry(caption(R.string.devices_title), caption(R.string.settings_devices_desc)) { open(Routes.DEVICES) }
                },
                ListRow(Routes.ABOUT, Unit) { entry(caption(R.string.settings_about)) { open(Routes.ABOUT) } }
              ))
            })
        }
    }
  }
}

internal fun contactProfileRow(
  user: ContactData,
  list: RecyclerListView,
  rows: RowsAdapter,
  openProfile: (UserProfileActivity, View) -> Unit
): ListRow {
  val key = user.userId.toString()
  return ListRow(key, user) {
    val title = user.displayName()
    val face = list.context.avatar(title, user.avatarURL)
      .apply { this.tag = user.userId }
    list.context.entry(title, user.username, face) {
      val page = UserProfileActivity(user)
        .apply {
          // A profile update can rebind or remove the tapped contact before the return trip.
          this.originReady = { rows.ready(list) }
          this.origin = {
            rows.attachedRow(list, key)
              ?.findViewWithTag<View>(user.userId)
          }
        }
      openProfile(page, face)
    }
      .apply { this.tag = key }
  }
}
