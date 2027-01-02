package io.github.kerynex.android.modules.contacts

import android.content.Context
import android.view.Gravity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.kerynex.android.core.PendingFriendRequest
import io.github.kerynex.android.modules.friends.FriendRequestsPresenter
import io.github.kerynex.android.modules.friends.FriendRequestState
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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

internal data class DirectoryExpansion(val groups: Boolean = false, val contacts: Boolean = true, val requests: Boolean = false)

internal class ContactsActivity(
  private val context: Context,
  private val presenter: ContactsPresenter,
  private val inbox: FriendRequestsPresenter,
  private val open: (String) -> Unit,
  private val profile: (UserProfileActivity, View) -> Unit,
  expanded: DirectoryExpansion = DirectoryExpansion()
) {
  private val header = ContactsBar(context, { open(Routes.CREATE_GROUP) }) {
    open(Routes.searchRoute(Routes.SEARCH_TAB_USERS))
  }
  private val rows = RowsAdapter().apply { stateRestorationPolicy = StateRestorationPolicy.PREVENT }
  private val list = context.items().apply { adapter = rows }
  private val layout = list.layoutManager as LinearLayoutManager
  private val refresh = SwipeRefreshLayout(context).apply {
    setColorSchemeColors(context.colors.primary)
    setOnRefreshListener {
      inbox.loadRequests()
      presenter.refreshGroups()
      presenter.refreshContacts()
    }
    addView(list)
  }
  // RecyclerView can report a scroll inside its parent's layout pass. Keep
  // the sibling set fixed and change only the children of a dedicated overlay.
  private val pinnedLayer = FrameLayout(context)
  private val body = FrameLayout(context).apply {
    addView(refresh)
    addView(pinnedLayer)
  }
  private val incoming = DirectorySection(context, R.string.contacts_new_friends, Glyph.ADD_FRIEND, expanded.requests, ::toggle)
  private val rooms = DirectorySection(context, R.string.contacts_group_chats, Glyph.CREATE_GROUP, expanded.groups, ::toggle)
  private val friends = DirectorySection(context, R.string.contacts_section_contacts, Glyph.CONTACTS, expanded.contacts, ::toggle)
  private val sections = listOf(incoming, rooms, friends)
  private var pending = FriendRequestState()
  private var people = DirectoryState<ContactData>(emptyList(), DirectoryPhase.LOADING)
  private var directory = DirectoryState<GroupData>(emptyList(), DirectoryPhase.LOADING)
  private var pinned: DirectorySection? = null
  private var pinnedSource: DirectorySection? = null
  private var anchor: DirectorySection? = null
  private var positions = emptyList<Int>()
  private val scroll = object : RecyclerView.OnScrollListener() {
    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = pin()
  }
  val expansion get() = DirectoryExpansion(rooms.expanded, friends.expanded, incoming.expanded)
  val root = context.column().apply {
    put(header.root)
    grow(body)
  }

  init {
    list.addOnScrollListener(scroll)
    render()
  }

  fun retainControls(retain: (Int, View) -> Unit) = retain(R.id.home_contacts_list, list)

  fun requests(state: FriendRequestState) {
    pending = state
    render()
  }

  fun showRequests() {
    anchor = incoming
    if (!incoming.expanded) incoming.toggle() else render()
  }

  fun translate() {
    sections.forEach { it.translate() }
    pinned?.root?.refreshTranslations()
    pinned?.translate()
  }

  fun contacts(state: DirectoryState<ContactData>) {
    people = state
    render()
  }

  fun groups(state: DirectoryState<GroupData>) {
    directory = state
    render()
  }

  private fun toggle(section: DirectorySection) {
    list.stopScroll()
    if (section === pinnedSource) anchor = section
    unpin()
    render()
  }

  private fun unpin() {
    pinned?.let { pinnedLayer.removeView(it.root) }
    pinned = null
    pinnedSource = null
  }

  private fun count(section: DirectorySection) = when (section) {
    incoming -> pending.items.size
    rooms -> directory.items.size
    else -> people.items.size
  }

  // Keep the real header in the list so its measured height and saved anchor
  // survive folding. The pinned copy delegates interaction to the original.
  private fun pin() {
    val first = layout.findFirstVisibleItemPosition()
    val index = positions.indexOfLast { it <= first }
    val section = sections.getOrNull(index)
    if (section == null || !section.expanded || (layout.findViewByPosition(positions[index])?.top ?: -1) >= 0) {
      unpin()
      return
    }
    if (section !== pinnedSource) {
      unpin()
      val copy = DirectorySection(context, section.title, section.icon, true) { section.toggle() }
      pinnedSource = section
      pinned = copy
      pinnedLayer.addView(copy.root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    val copy = pinned ?: return
    copy.count(count(section))
    val next = positions.getOrNull(index + 1)?.let { layout.findViewByPosition(it)?.top }
    copy.root.translationY = if (next == null) 0f else minOf(0, next - maxOf(copy.root.height, 56.dpi)).toFloat()
  }

  private fun render() {
    sections.forEach { it.count(count(it)) }
    if (listOf(pending.phase, people.phase, directory.phase).none { it == DirectoryPhase.LOADING }) {
      refresh.isRefreshing = false
    }
    val headers = mutableListOf<Int>()
    val content = buildList {
      for (section in sections) {
        headers += size
        add(ListRow("section-${section.title}", Unit) {
          (section.root.parent as? ViewGroup)?.removeView(section.root)
          section.root.refreshTranslations()
          section.root
        })
        if (!section.expanded) continue
        when (section) {
          incoming -> {
            pending.items.forEach { item ->
              val id = item.request.requestId
              val busy = id in pending.answering
              add(ListRow("request-$id", item to busy) { requestRow(item, busy) })
            }
            retry("requests", pending.phase, inbox::loadRequests)
          }
          rooms -> {
            directory.items.forEach { add(groupRow(it)) }
            retry("groups", directory.phase, presenter::refreshGroups)
          }
          friends -> {
            people.items.forEach { add(contactProfileRow(it, list, rows, profile)) }
            retry("contacts", people.phase, presenter::refreshContacts)
          }
        }
      }
    }
    rows.submitRows(content) {
      positions = headers
      if (sections.none { it.expanded && when (it) {
            incoming -> pending.phase == DirectoryPhase.LOADING
            rooms -> directory.phase == DirectoryPhase.LOADING
            else -> people.phase == DirectoryPhase.LOADING
          } }) rows.stateRestorationPolicy = StateRestorationPolicy.ALLOW
      anchor?.let {
        layout.scrollToPositionWithOffset(headers[sections.indexOf(it)], 0)
        anchor = null
      }
      pin()
    }
  }

  private fun MutableList<ListRow>.retry(key: String, phase: DirectoryPhase, load: () -> Unit) {
    if (phase == DirectoryPhase.FAILED) add(ListRow("retry-$key", Unit) {
      context.action(context.caption(R.string.retry), click = load)
    })
  }

  private fun requestRow(item: PendingFriendRequest, busy: Boolean): View = with(context) {
    val request = item.request
    val id = request.requestId
    val user = item.sender
    val name = user?.displayName() ?: getString(R.string.friend_request_user, request.fromUserId)
    column().apply {
      val face = avatar(name, user?.avatarURL)
      put(entry(name, user?.username.orEmpty().asHandle(), face) {
        profile(if (user == null) UserProfileActivity(request.fromUserId) else UserProfileActivity(user), face)
      })
      request.message?.takeIf { it.isNotBlank() }?.let { greeting ->
        put(label(greeting).apply { pad(16, 4) })
      }
      put(row().apply {
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        pad(12, 4)
        put(label(caption(R.string.friend_requests_ignore), 14, colors.onSurfaceVariant).center().apply {
          pad(12, 0)
          setOnClickListener { inbox.ignoreRequest(id) }
          isEnabled = !busy
        }, height = 48.dpi)
        put(iconButton(Glyph.CLOSE, R.string.friend_requests_reject) { inbox.rejectRequest(id) }
          .apply { isEnabled = !busy }, 48.dpi, 48.dpi)
        put(iconButton(Glyph.ACCEPT, R.string.friend_requests_accept) { inbox.acceptRequest(id) }
          .apply {
            isEnabled = !busy
            setColorFilter(colors.primary)
          }, 48.dpi, 48.dpi)
        alpha = if (busy) 0.5f else 1f
      })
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

  fun close() {
    unpin()
    refresh.setOnRefreshListener(null)
    list.removeOnScrollListener(scroll)
    list.adapter = null
    rows.submitList(null)
  }
}
