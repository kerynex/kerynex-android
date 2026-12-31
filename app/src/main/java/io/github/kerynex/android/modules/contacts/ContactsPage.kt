package io.github.kerynex.android.modules.contacts

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.R
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.GroupData
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.main.contactProfileRow
import io.github.kerynex.android.modules.profile.UserProfileActivity
import io.github.kerynex.android.widgets.*

internal class ContactsPage(
  private val context: Context,
  private val presenter: ContactsPresenter,
  private val open: (String) -> Unit,
  private val profile: (UserProfileActivity, View) -> Unit
) {
  private val content = DirectoryPager(context)
  private val pager = content.pager
  private val header = ContactsBar(
    context,
    select = { pager.setCurrentItem(it, true) },
    requests = { open(Routes.FRIEND_REQUESTS) },
    add = {
      if (0 == pager.currentItem) {
        open(Routes.searchRoute(Routes.SEARCH_TAB_USERS))
      } else {
        open(Routes.CREATE_GROUP)
      }
    }
  )
  private val friends = DirectoryList(
    context, R.drawable.ic_ms_contacts, R.string.contacts_empty, R.string.contacts_empty_desc,
    R.string.contacts_load_failed, loadingBackground = true, retry = presenter::refreshContacts
  )
  private val rooms = DirectoryList(
    context, R.drawable.ic_ms_groups, R.string.contacts_groups_empty, R.string.contacts_groups_empty_desc,
    loadingBackground = true, retry = presenter::refreshGroups
  )
  private val search = context.field(R.string.group_chats_search_placeholder)
  private val groupPage = context.column()
    .apply {
      this.addView(search, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        .apply {
          this.marginStart = 16.dpi
          this.marginEnd = 16.dpi
          this.bottomMargin = 8.dpi
        })
      this.grow(rooms.root)
    }
  private var people = emptyList<ContactData>()
  private var directory = DirectoryState<GroupData>(emptyList(), DirectoryPhase.LOADING)
  private var filtered = emptyList<GroupData>()
  private val query = search.doAfterTextChanged { renderGroups() }
  private val selection = object : ViewPager2.OnPageChangeCallback() {
    override fun onPageSelected(position: Int) {
      header.selectTab(position)
      if (0 == position && search.hasFocus()) {
        search.hideIme()
      }
    }

    override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
      header.slide((position + positionOffset).coerceIn(0f, 1f))
    }
  }
  val root = context.column()
    .apply {
      this.put(header.root)
      this.grow(content)
    }

  init {
    pager.run {
      adapter = TabAdapter(listOf(lazy { friends.root }, lazy { groupPage }))
      offscreenPageLimit = 1
      registerOnPageChangeCallback(selection)
    }
  }

  fun retainControls(retain: (Int, View) -> Unit) {
    retain(R.id.home_contacts_list, friends.list)
    retain(R.id.home_groups_list, rooms.list)
    retain(R.id.home_groups_query, search)
  }

  val showingGroups: Boolean get() = 1 == pager.currentItem

  fun showGroups() {
    pager.setCurrentItem(1, false)
    header.selectTab(1)
    header.slide(1f)
  }

  fun requests(count: Int) {
    header.requests(count)
  }

  fun contacts(state: DirectoryState<ContactData>) {
    friends.status(state.phase, state.items.isEmpty())
    if (people != state.items) {
      people = state.items
      friends.rows.submitRows(people.map { contactProfileRow(it, friends.list, friends.rows, profile) })
    }
  }

  fun groups(state: DirectoryState<GroupData>) {
    directory = state
    renderGroups()
  }

  private fun renderGroups() = with(context) {
    val groups = filterGroups(directory.items, search.text.toString())
    rooms.status(directory.phase, groups.isEmpty(), groups.isEmpty() && directory.items.isNotEmpty())
    if (filtered == groups) {
      return@with
    }
    filtered = groups
    rooms.rows.submitRows(groups.map { group ->
      val id = group.groupId.toString()
      ListRow(id, group) {
        entry(group.name, group.description, avatar(group.name, group.avatarURL),
          iconButton(Glyph.CHATS, R.string.profile_message) { open(Routes.chatRoute(id)) }) {
          open(Routes.groupDetailRoute(group.groupId))
        }
      }
    })
  }

  fun close() {
    search.removeTextChangedListener(query)
    pager.run {
      unregisterOnPageChangeCallback(selection)
      adapter = null
    }
    friends.close()
    rooms.close()
  }
}

internal fun filterGroups(groups: List<GroupData>, query: String): List<GroupData> {
  val text = query.trim()
  if (text.isEmpty()) {
    return groups
  }
  return groups.filter { it.name.contains(text, ignoreCase = true) || it.description.contains(text, ignoreCase = true) }
}
