package io.github.kerynex.android.modules.contacts

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.RecyclerView.Adapter.StateRestorationPolicy
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import io.github.kerynex.android.R
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.GroupData
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.main.contactProfileRow
import io.github.kerynex.android.modules.profile.UserProfileActivity
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal data class DirectoryExpansion(val groups: Boolean = false, val contacts: Boolean = true)

internal class ContactsActivity(
  private val context: Context,
  private val presenter: ContactsPresenter,
  private val open: (String) -> Unit,
  private val profile: (UserProfileActivity, View) -> Unit,
  expanded: DirectoryExpansion = DirectoryExpansion()
) {
  private val header = ContactsBar(
    context,
    requests = { open(Routes.FRIEND_REQUESTS) },
    add = { open(Routes.searchRoute(Routes.SEARCH_TAB_USERS)) }
  )
  private val rows = RowsAdapter()
    .apply {
      // A header-only list would consume the previous theme's scroll anchor too early.
      this.stateRestorationPolicy = StateRestorationPolicy.PREVENT
    }
  private val list = context.items()
    .apply {
      this.adapter = rows
      this.itemAnimator = DefaultItemAnimator()
        .apply {
          this.supportsChangeAnimations = false
          this.moveDuration = 200L
          this.addDuration = 140L
          this.removeDuration = 120L
        }
    }
  private val refresh = SwipeRefreshLayout(context)
    .apply {
      this.setColorSchemeColors(context.colors.primary)
      this.setOnRefreshListener { refreshVisible() }
      this.addView(list)
    }
  private val rooms = DirectorySection(context, R.string.contacts_group_chats, Glyph.CREATE_GROUP, expanded.groups, ::onToggle)
  private val friends = DirectorySection(context, R.string.contacts_section_contacts, Glyph.CONTACTS, expanded.contacts, ::onToggle)
  private val search = context.field(R.string.group_chats_search_placeholder)
    .apply {
      this.imeOptions = EditorInfo.IME_ACTION_SEARCH
      this.setOnEditorActionListener { _, action, _ ->
        if (EditorInfo.IME_ACTION_SEARCH == action) {
          this.hideIme()
          true
        } else {
          false
        }
      }
    }
  private val groupTools = context.row()
    .apply {
      this.setPaddingRelative(32.dpi, 4.dpi, 8.dpi, 8.dpi)
      this.grow(search)
      this.put(context.iconButton(Glyph.CREATE_GROUP, R.string.group_chats_create) {
        search.hideIme()
        open(Routes.CREATE_GROUP)
      }, 48.dpi, 48.dpi, gap = 8)
    }
  private var people = DirectoryState<ContactData>(emptyList(), DirectoryPhase.LOADING)
  private var directory = DirectoryState<GroupData>(emptyList(), DirectoryPhase.LOADING)
  private val watcher = search.doAfterTextChanged { render() }
  val expansion get() = DirectoryExpansion(rooms.expanded, friends.expanded)
  val root = context.column()
    .apply {
      this.put(header.root)
      this.grow(list.withLoadingBackground(refresh))
    }

  init {
    render()
  }

  fun retainControls(retain: (Int, View) -> Unit) {
    retain(R.id.home_contacts_list, list)
    retain(R.id.home_groups_query, search)
  }

  fun requests(count: Int) {
    header.requests(count)
  }

  fun translate() {
    rooms.translate()
    friends.translate()
    groupTools.refreshTranslations()
  }

  fun contacts(state: DirectoryState<ContactData>) {
    people = state
    render()
  }

  fun groups(state: DirectoryState<GroupData>) {
    directory = state
    render()
  }

  private fun onToggle() {
    list.stopScroll()
    if (!rooms.expanded && search.hasFocus()) {
      search.hideIme()
    }
    render()
  }

  private fun refreshVisible() {
    if (rooms.expanded) {
      presenter.refreshGroups()
    }
    if (friends.expanded) {
      presenter.refreshContacts()
    }
  }

  // The search editor and both folding icons survive list diffs and row recycling.
  private fun control(key: String, view: View) = ListRow(key, Unit) {
    (view.parent as? ViewGroup)?.removeView(view)
    view.refreshTranslations()
    view
  }

  private fun render() {
    val groupsOpen = rooms.expanded
    val contactsOpen = friends.expanded
    val waitingGroups = groupsOpen && directory.items.isEmpty() && DirectoryPhase.LOADING == directory.phase
    val waitingPeople = contactsOpen && people.items.isEmpty() && DirectoryPhase.LOADING == people.phase
    val loading = (waitingGroups || waitingPeople) && (!groupsOpen || waitingGroups) && (!contactsOpen || waitingPeople)
    val refreshing = groupsOpen && DirectoryPhase.LOADING == directory.phase || contactsOpen && DirectoryPhase.LOADING == people.phase
    refresh.isEnabled = groupsOpen || contactsOpen
    if (loading || !refreshing) {
      refresh.isRefreshing = false
    }
    list.showLoading(loading, headerCount = if (groupsOpen) 3 else 2)
    rows.submitRows(buildList {
      add(control("groups", rooms.root))
      if (groupsOpen) {
        add(control("group-tools", groupTools))
        if (!loading) {
          val filtered = filterGroups(directory.items, search.text.toString())
          val noMatch = filtered.isEmpty() && directory.items.isNotEmpty()
          status(
            "group-status", directory.phase, filtered.isEmpty(), R.drawable.ic_ms_groups,
            if (noMatch) R.string.group_chats_no_match else R.string.contacts_groups_empty,
            if (noMatch) R.string.group_chats_no_match_desc else R.string.contacts_groups_empty_desc,
            R.string.request_error, presenter::refreshGroups
          )
          filtered.forEach { add(groupRow(it)) }
        }
      }
      add(control("contacts", friends.root))
      if (contactsOpen && !loading) {
        status(
          "people-status", people.phase, people.items.isEmpty(), R.drawable.ic_ms_contacts,
          R.string.contacts_empty, R.string.contacts_empty_desc, R.string.contacts_load_failed, presenter::refreshContacts
        )
        people.items.forEach { add(contactProfileRow(it, list, rows, profile)) }
      }
    }) {
      if (!waitingGroups && !waitingPeople && StateRestorationPolicy.PREVENT == rows.stateRestorationPolicy) {
        rows.stateRestorationPolicy = StateRestorationPolicy.ALLOW
      }
    }
  }

  private fun groupRow(group: GroupData) = ListRow("group-${group.groupId}", group) {
    with(context) {
      val id = group.groupId.toString()
      entry(group.name, group.description, avatar(group.name, group.avatarURL),
        iconButton(Glyph.CHATS, R.string.profile_message) { open(Routes.chatRoute(id)) }) {
        open(Routes.groupDetailRoute(group.groupId))
      }
        .apply { this.setPaddingRelative(32.dpi, paddingTop, paddingEnd, paddingBottom) }
    }
  }

  private fun MutableList<ListRow>.status(
    key: String,
    phase: DirectoryPhase,
    empty: Boolean,
    icon: Int,
    title: Int,
    detail: Int,
    failure: Int,
    retry: () -> Unit
  ) {
    if (!empty && DirectoryPhase.FAILED != phase) {
      return
    }
    add(ListRow(key, Triple(phase, empty, title)) {
      with(context) {
        when {
          DirectoryPhase.LOADING == phase -> FrameLayout(context)
            .apply {
              this.minimumHeight = 88.dpi
              this.addView(loadingIndicator(), FrameLayout.LayoutParams(48.dpi, 48.dpi, Gravity.CENTER))
            }
          !empty                          -> entry(caption(failure), suffix = action(caption(R.string.retry), click = retry))
          else                            -> column()
            .apply {
              val failed = DirectoryPhase.FAILED == phase
              this.gravity = Gravity.CENTER
              this.pad(24, 24)
              this.put(ImageView(context)
                .apply {
                  this.setImageResource(icon)
                  this.setColorFilter(colors.primary)
                }, 48.dpi, 48.dpi)
              this.put(label(caption(if (failed) failure else title), 16, bold = true)
                .center(), gap = 12)
              if (failed) {
                this.put(action(caption(R.string.retry), click = retry), ViewGroup.LayoutParams.WRAP_CONTENT, gap = 4)
              } else {
                this.put(label(caption(detail), 14, colors.onSurfaceVariant)
                  .center(), gap = 4)
              }
            }
        }
      }
    })
  }

  fun close() {
    search.removeTextChangedListener(watcher)
    refresh.setOnRefreshListener(null)
    list.run {
      itemAnimator = null
      showLoading(false)
      adapter = null
    }
    rows.submitList(null)
  }
}

internal fun filterGroups(groups: List<GroupData>, query: String): List<GroupData> {
  val text = query.trim()
  if (text.isEmpty()) {
    return groups
  }
  return groups.filter { it.name.contains(text, ignoreCase = true) || it.description.contains(text, ignoreCase = true) }
}
