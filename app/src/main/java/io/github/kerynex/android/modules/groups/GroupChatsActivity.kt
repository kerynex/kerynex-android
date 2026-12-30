package io.github.kerynex.android.modules.groups

import android.view.View
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*

internal class GroupChatsActivity : Page(Routes.GROUP_CHATS) {
  private val presenter by lazy { own(providers.groupChats.get()) }

  override fun body(): View = with(host) {
    val list = items()
    val filter = field(R.string.group_chats_search_placeholder)
    fun render(state: GroupChatsUiState) {
      val groups = state.groups.filter { it.name.contains(filter.text.toString().trim(), true) }
      list.showRows(groups.map { group ->
        ListRow(group.groupId.toString(), group) {
          entry(group.name, group.description, avatar(group.name, group.avatarUrl),
            iconButton(Glyph.CHATS, R.string.profile_message) { open(Routes.chatRoute(group.groupId.toString())) }) {
            open(Routes.groupDetailRoute(group.groupId))
          }
        }
      }.ifEmpty {
        listOf(ListRow("empty", state to filter.text.toString()) {
          action(getString(when {
            null != state.error      -> R.string.retry
            state.isLoading          -> R.string.loading
            filter.text.isNotBlank() -> R.string.group_chats_no_match
            else                     -> R.string.contacts_groups_empty
          }), click = presenter::refresh)
        })
      })
    }
    watch(presenter.uiState, ::render)
    filter.doAfterTextChanged { render(presenter.uiState.value) }
    column().apply {
      put(top(getString(R.string.contacts_group_chats), ::back, iconButton(Glyph.ADD, R.string.group_chats_create) { open(Routes.CREATE_GROUP) }))
      put(filter)
      grow(list)
    }
  }

  override fun onStart() {
    super.onStart()
    presenter.refresh()
  }
}

internal class CreateGroupActivity : Page(Routes.CREATE_GROUP) {
  override fun body(): View = with(host) {
    val presenter = own(providers.createGroup.get())
    val members = section("")
    val list = items()
    val name = field(R.string.create_group_name)
    name.doAfterTextChanged { presenter.setGroupName(it.toString()) }
    val create = action(getString(R.string.create_group_action), true, presenter::createGroup)
    watch(presenter.uiState) { state ->
      members.text = getString(R.string.create_group_members, state.selectedIds.size)
      create.isEnabled = 2 <= state.selectedIds.size && state.groupName.isNotBlank() && !state.isCreating
      list.showRows(state.contacts.map { user ->
        val selected = user.userId in state.selectedIds
        ListRow(user.userId.toString(), user to selected) {
          val checked = CheckBox(host).apply {
            this.isChecked = selected
            this.isClickable = false
          }
          entry(user.displayName(), user.username, avatar(user.displayName(), user.avatarUrl), checked) { presenter.toggleMember(user.userId) }
        }
      })
      notice(state.error)
      state.createdGroupId?.let { group ->
        create.post {
          if (lifetime.isActive) {
            finishThen { navigate(Routes.groupDetailRoute(group)) }
          }
        }
      }
    }
    column().apply {
      put(top(getString(R.string.create_group_title), ::back))
      put(name)
      put(members)
      grow(list)
      put(create)
    }
  }
}
