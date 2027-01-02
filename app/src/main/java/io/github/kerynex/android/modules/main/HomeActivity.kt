package io.github.kerynex.android.modules.main

import io.github.kerynex.android.ktv.dpi
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.content.Intent
import android.net.Uri
import android.os.Parcelable
import android.util.SparseArray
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
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.modules.agents.AgentList
import io.github.kerynex.android.modules.agents.AgentsPresenter
import io.github.kerynex.android.modules.contacts.ContactsDot
import io.github.kerynex.android.modules.contacts.ContactsActivity
import io.github.kerynex.android.modules.contacts.DirectoryExpansion
import io.github.kerynex.android.modules.conversations.*
import io.github.kerynex.android.modules.profile.ProfilePresenter
import io.github.kerynex.android.modules.profile.ProfileUiState
import io.github.kerynex.android.modules.profile.UserProfileActivity
import io.github.kerynex.android.modules.search.SearchActivity
import io.github.kerynex.android.modules.search.SearchContent
import io.github.kerynex.android.modules.search.SearchCloseDrawable
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import java.time.ZoneId
import java.util.Locale

internal class HomeActivity(private val restoredSection: String? = null) : BaseActivity(Routes.MAIN) {
  private val tabs = listOf(R.string.tab_chats, R.string.tab_contacts, R.string.tab_discover, R.string.tab_me)
  private val icons = listOf(Glyph.CHATS, Glyph.CONTACTS, Glyph.DISCOVER, Glyph.ME)
  private lateinit var stage: FrameLayout
  private var menu: FloatingMenu? = null
  private val swipes = ConversationSwipes()
  private val agentDirectory: AgentsPresenter by lazy { own(providers.agents.get()) }
  private lateinit var pager: ViewPager2
  private lateinit var bar: LinearLayout
  private val directory by lazy { own(providers.contacts.get()) }
  private lateinit var contactsDot: ContactsDot
  private var contactsPage: ContactsActivity? = null
  private var directoryExpansion = DirectoryExpansion(groups = Routes.GROUP_CHATS == restoredSection)
  private var me: MeActivity? = null
  private var preview: Pair<Context, String>? = null
  private var language = io.github.kerynex.android.util.LocaleManager.SYSTEM
  private var cacheBytes: Long? = null
  private var profile: ProfilePresenter? = null
  private var initialProfile: ProfileUiState? = null
  private var restoredTab: Int? = null
  private var tabState = SparseArray<Parcelable>()
  private val tabControls = mutableListOf<View>()

  // RecyclerView defers its saved anchor until PREVENT_WHEN_EMPTY allows restoration.
  private fun retainControl(id: Int, view: View) {
    view.id = id
    tabControls.add(view)
    if (null != tabState[id]) {
      view.restoreHierarchyState(tabState)
    }
  }

  // Retain data, never a View or a callback owned by the outgoing theme.
  fun themedCopy(): HomeActivity {
    tabControls.forEach { it.saveHierarchyState(tabState) }
    return HomeActivity()
      .also {
        it.restoredTab = pager.currentItem
        it.directoryExpansion = contactsPage?.expansion ?: directoryExpansion
        it.initialProfile = initialProfile ?: profile?.uiState?.value
        it.tabState = tabState
        it.language = language
        it.cacheBytes = cacheBytes
      }
  }

  private val selection = object : ViewPager2.OnPageChangeCallback() {
    override fun onPageSelected(position: Int) {
      host.currentFocus?.hideIme()
      if (0 != position) {
        swipes.close()
        menu?.reset()
      }
      tabs.indices.forEach { bar.getChildAt(it).isSelected = it == position }
    }

    override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
      tint(position + positionOffset)
    }
  }

  override fun onCreateView(): View = with(host) {
    stage = FrameLayout(host)
    pager = ViewPager2(host)
    bar = row()
      .actionBarSurface()
    tabs.forEachIndexed { index, title ->
      val tab = bar.grow(label(caption(title), 12)
        .center()
        .apply {
          this.press { switchTo(index) }
          this.setCompoundDrawablesWithIntrinsicBounds(null, symbol(icons[index]), null, null)
          this.pad(4, 10)
          this.compoundDrawablePadding = 4.dpi
        })
      if (R.string.tab_contacts == title) {
        contactsDot = ContactsDot(tab)
      }
    }
    // The bottom bar is visible before the directory page is ever inflated.
    watch(directory.pendingCount) { count ->
      contactsDot.update(count)
      contactsPage?.requests(count)
    }
    val pages = listOf(
      lazy {
        Chats()
          .create()
      },
      lazy {
        val page = ContactsActivity(host, directory, ::navigateTo, ::presentActivity, directoryExpansion)
        contactsPage = page
        page.retainControls(::retainControl)
        page.requests(contactsDot.count)
        watch(directory.contacts, page::contacts)
        watch(directory.groups, page::groups)
        page.root
      },
      lazy { createDiscover() },
      lazy {
        createMe()
      }
    )
    pager.adapter = TabAdapter(pages)
    pager.registerOnPageChangeCallback(selection)
    val initial = restoredTab ?: when (restoredSection) {
      Routes.GROUP_CHATS -> 1
      Routes.AGENT_SEARCH,
      Routes.AGENT_ADMIN -> 2
      Routes.SETTINGS    -> 3
      else               -> 0
    }
    pager.setCurrentItem(initial, false)
    tint(initial.toFloat())
    // Even the expanded menu stays within the pager, above the navigation bar's top edge.
    stage.addView(pager, MATCH_PARENT, MATCH_PARENT)
    column()
      .apply {
        this.grow(stage)
        this.put(bar)
      }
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

  override fun interceptBack() = (menu?.collapse() ?: false) || swipes.close()

  override fun onStart() {
    super.onStart()
    profile?.loadProfile()
  }

  override fun onStop() {
    swipes.close()
    menu?.reset()
    super.onStop()
  }

  override fun onDestroy() {
    tabControls.clear()
    pager.unregisterOnPageChangeCallback(selection)
    contactsPage?.close()
    contactsPage = null
    me?.close()
    me = null
    preview = null
    contactsDot.close()
    pager.adapter = null
    super.onDestroy()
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

  private fun searchTitle(key: Int) = host.label(host.caption(key), 22, host.colors.primary)
    .single()
    .apply {
      this.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      this.gravity = Gravity.START or Gravity.CENTER_VERTICAL
      this.setPaddingRelative(24.dpi, 0, 0, 0)
    }

  private fun searchBar(
    title: TextView,
    list: RecyclerListView,
    description: Int,
    beforeSearch: ImageButton? = null,
    page: () -> SearchActivity
  ): Actionbar {
    val header = Actionbar(host)
    val search = host.iconButton(Glyph.SEARCH, description) {
      if (isCurrentPage() && ViewPager2.SCROLL_STATE_IDLE == pager.scrollState) {
        list.stopScroll()
        val next = page()
        next.origin = { header }
        presentActivity(next)
      }
    }
      .apply { this.setImageDrawable(SearchCloseDrawable(host.colors.onSurface)) }
    return header.apply {
      this.content(title)
      if (null != beforeSearch) {
        this.action(beforeSearch)
      }
      this.action(search)
    }
  }

  private inner class Chats {
    private val rows = RowsAdapter()

    fun create() = with(host) {
      val presenter = own(providers.conversationList.get())
      watch(presenter.deleteFailures) { notice(getString(it)) }
      val list = items()
        .apply { this.adapter = rows }
      retainControl(R.id.home_chats_list, list)
      list.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: androidx.recyclerview.widget.RecyclerView, newState: Int) {
          if (androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE != newState) {
            swipes.close()
          }
        }
      })
      val refresh = MessageRefreshLayout(host)
        .apply {
          this.setColorSchemeColors(colors.primary)
          this.setOnRefreshListener(presenter::refresh)
          this.addView(list)
        }
      val body = list.withLoadingBackground(refresh)
      list.showLoading(true)
      val title = searchTitle(R.string.app_name)
      val header = searchBar(title, list, R.string.search_placeholder) { SearchActivity(usersOnly = false) }
      watch(own(providers.connection.get()).connectionStatus) { value ->
        val key = when (value) {
          ConnectionStatus.CONNECTING   -> R.string.status_connecting
          ConnectionStatus.RECONNECTING -> R.string.status_reconnecting
          ConnectionStatus.DISCONNECTED -> R.string.status_disconnected
          else                          -> R.string.app_name
        }
        val caption = caption(key)
        title.run {
          setTag(R.id.localized_text, caption)
          text = caption
        }
      }
      watch(presenter.uiState) { state ->
        val phase = resolveConversationListPhase(state)
        refresh.isRefreshing = state.isPullRefreshing && state.conversations.isNotEmpty()
        list.showLoading(ConversationListPhase.LOADING == phase)
        when (phase) {
          ConversationListPhase.ERROR -> list.emptyState(
            R.drawable.ic_ms_forum, R.string.conversations_refresh_failed, R.string.retry, action = presenter::refresh
          )
          ConversationListPhase.EMPTY -> list.emptyState(
            R.drawable.ic_ms_forum, R.string.conversations_empty, R.string.conversations_empty_desc
          ) {
            open(Routes.searchRoute(Routes.SEARCH_TAB_USERS))
          }
          else                        -> Unit
        }
        rows.submitRows(buildList {
          if (null != state.error && state.conversations.isNotEmpty()) {
            add(ListRow("retry", state.error) {
              entry(caption(R.string.conversations_refresh_failed), suffix = action(caption(R.string.retry), click = presenter::refresh))
            })
          }
          state.conversations.forEach { item ->
            add(ListRow(item.conversationId, item) { conversation(item, list, presenter) })
          }
          if (state.conversations.isNotEmpty() && state.hasMore) {
            add(ListRow("more", state.isLoadingMore to state.loadMoreFailed) {
              if (state.isLoadingMore) {
                FrameLayout(host)
                  .apply { this.addView(loadingIndicator(), FrameLayout.LayoutParams(40.dpi, 40.dpi, Gravity.CENTER)) }
              } else {
                val label = if (state.loadMoreFailed) R.string.conversations_load_more_retry else R.string.conversations_load_more
                action(caption(label), click = presenter::loadMore)
              }
            })
          }
        })
      }
      list.setPadding(0, 0, 0, 88.dpi)
      column()
        .apply {
          this.put(header)
          this.grow(body
            .apply {
              this@HomeActivity.menu = FloatingMenu(
                stage, this, list, ::scan,
                onFriend = { open(Routes.searchRoute(Routes.SEARCH_TAB_USERS)) },
                onGroup = { open(Routes.CREATE_GROUP) }
              )
              refresh.menu = menu
            })
        }
    }

    private fun conversation(item: ConversationData, list: RecyclerListView, presenter: ConversationListPresenter) = with(host) {
      val title = item.displayTitle(host)
      val time = formatConversationTime(item.activityTime, System.currentTimeMillis(), ZoneId.systemDefault(), Locale.getDefault(), getString(R.string.conversations_yesterday))
      val end = column()
        .apply {
          this.gravity = Gravity.END
          this.put(label(time, 12, colors.onSurfaceVariant), WRAP_CONTENT)
          if (0 < item.unreadCount) {
            val count = if (99 < item.unreadCount) getString(R.string.unread_overflow) else item.unreadCount.toString()
            this.put(label(count, 12, colors.onPrimary, true)
              .center()
              .apply {
                this.background = box(if (item.isMuted) colors.secondary else colors.primary, 18)
                this.minWidth = 22.dpi
                this.pad(6, 4)
              }, WRAP_CONTENT, gap = 4)
          } else if (item.isMuted) {
            this.put(label(caption(R.string.conversations_muted), 12, colors.secondary), gap = 4)
          }
        }
      val conversationId = item.conversationId
      val swipe = ConversationSwipeRow(host)
        .apply { this.tag = conversationId }
      val row = entry(title, item.localizedPreviewText(host), avatar(title, item.avatarURL, 50), end, renderEmoji = true)
        .apply {
          this.press(colors.surface, 0) {
            // Start with the title and avatar already on screen while the local chat opens.
            val chat = ChatActivity(conversationId, 0L, title, item.avatarURL)
              .apply {
                this.originReady = { rows.ready(list) }
                this.origin = { rows.attachedRow(list, conversationId) }
              }
            presentActivity(chat, swipe)
          }
        }
      swipe.bind(row, swipes) {
        if (isCurrentPage() && swipe.isAttachedToWindow) {
          val clear = CheckBox(host)
            .apply { this.setText(R.string.conversation_delete_clear) }
          show(
            AlertDialog.Builder(host)
              .setTitle(getString(R.string.conversation_delete_title, title))
              .setMessage(R.string.conversation_delete_note)
              .setView(column()
                .apply {
                  this.pad(20, 4)
                  this.put(clear)
                })
              .setNegativeButton(R.string.cancel, null)
              .setPositiveButton(R.string.chat_action_delete) { _, _ ->
                if (isCurrentPage()) {
                  presenter.deleteConversation(conversationId, clear.isChecked)
                }
              }
          )
        }
      }
      swipe
    }
  }

  private fun createDiscover(): View = with(host) {
    val presenter = agentDirectory
    val results = AgentList(host, presenter, searching = false) { contact(it) }
    retainControl(R.id.home_discover_list, results.list)
    watch(presenter.contactNotices) { notice(getString(it)) }
    watch(presenter.uiState, results::render)
    val title = searchTitle(R.string.agents_title)
    val header = searchBar(title, results.list, R.string.agents_search, createAgentButton, ::agentSearch)
    column()
      .apply {
        this.put(header)
        this.grow(results.list)
      }
  }

  private val createAgentButton by lazy {
    host.iconButton(Glyph.ADD, R.string.agent_create) {
      if (isCurrentPage() && ViewPager2.SCROLL_STATE_IDLE == pager.scrollState) {
        host.currentFocus?.hideIme()
        open(Routes.agentRoute(0))
      }
    }
  }

  internal fun agentSearch() = SearchActivity(
    route = Routes.AGENT_SEARCH,
    hint = R.string.agents_search
  ) {
    // Bind after the home page has a host. Restoring a saved stack builds the routes first.
    val presenter = this@HomeActivity.agentDirectory
    val context = this@HomeActivity.host
    val results = AgentList(context, presenter, searching = true, openChat = ::openContact)
    observe(presenter.searchState, results::render)
    observe(presenter.contactNotices) { context.notice(context.getString(it)) }
    // Home resumes before the closing animation finishes. Keep the covered action
    // disabled until the search page has actually left the screen.
    createAgentButton.isEnabled = false
    SearchContent(
      results.list,
      { presenter.search(it) },
      results.list::setKeyboardInset
    ) {
      presenter.closeSearch()
      createAgentButton.isEnabled = true
    }
  }

  private fun createMe(): View {
    val account = own(providers.profile.get())
    profile = account
    val page = MeActivity(
      host,
      logoutButton(allDevices = false),
      navigate = ::navigateTo,
      openSafety = { safety.open() },
      retry = account::loadProfile,
      toggleTheme = host::toggleTheme
    ) { face ->
      open(Routes.EDIT_PROFILE) { face }
    }
    me = page
    retainControl(R.id.home_me_list, page.list)
    updateMe()
    watch(account.uiState) { state ->
      if (!state.isLoading || null != state.profile) {
        initialProfile = null
      }
      page.render(initialProfile ?: state)
    }
    watch(own(providers.languageSettings.get()).selectedLocale) { tag ->
      language = tag
      val pending = preview
      // Switching to the system default may keep the effective locale and deliver no configuration change.
      if (null != pending && tag == pending.second &&
        host.resources.configuration.locales[0].language == pending.first.resources.configuration.locales[0].language) {
        finishLanguage()
      } else {
        updateMe()
      }
    }
    watch(host.preferences.lastCacheSize) { bytes ->
      cacheBytes = bytes
      updateMe()
    }
    return page.root
  }

  // During a pop the old locale is still active. Replayed preferences must not overwrite the preview.
  fun prepareLanguage(target: Context, tag: String) {
    preview = target to tag
    bar.refreshTranslations(target.resources)
    updateMe()
  }

  fun finishLanguage() {
    preview = null
    bar.refreshTranslations()
    contactsDot.update(contactsDot.count)
    contactsPage?.requests(contactsDot.count)
    contactsPage?.translate()
    updateMe()
  }

  private fun updateMe() {
    val requested = preview
    me?.translate(requested?.first ?: host, requested?.second ?: language, cacheBytes)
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
    val title = user.nickname.ifBlank { user.displayName() }
    val signature = user.signature.takeUnless { it.isNullOrBlank() } ?: list.context.caption(R.string.contacts_no_signature)
    val face = list.context.avatar(title, user.avatarURL)
      .apply { this.tag = user.userId }
    list.context.entry(title, signature, face) {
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
      .apply {
        this.tag = key
        this.setPaddingRelative(32.dpi, paddingTop, paddingEnd, paddingBottom)
      }
  }
}
