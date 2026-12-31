package io.github.kerynex.android.modules.groups

import android.view.View
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive

internal class CreateGroupActivity : BaseActivity(Routes.CREATE_GROUP) {
  override fun onCreateView(): View = with(host) {
    val presenter = own(providers.createGroup.get())
    val members = section("")
    val list = items()
    val name = field(R.string.create_group_name)
    name.doAfterTextChanged { presenter.setGroupName(it.toString()) }
    val create = progressButton(R.string.create_group_action, presenter::createGroup)
    watch(presenter.uiState) { state ->
      members.text = getString(R.string.create_group_members, state.selectedIds.size)
      create.loading = state.isCreating
      create.isEnabled = 2 <= state.selectedIds.size && state.groupName.isNotBlank() && !state.isCreating
    }
    // Typing a group name does not change the selectable rows.
    watch(presenter.uiState
      .map { it.copy(groupName = "", isCreating = false) }
      .distinctUntilChanged()) { state ->
      if (state.contacts.isEmpty() && !state.loadingContacts) {
        if (state.contactsFailed) {
          list.emptyState(R.drawable.ic_ms_contacts, R.string.contacts_load_failed, R.string.retry, action = presenter::loadContacts)
        } else {
          list.emptyState(R.drawable.ic_ms_contacts, R.string.contacts_empty)
        }
      }
      list.showLoading(state.loadingContacts && state.contacts.isEmpty())
      list.showRows(state.contacts.map { user ->
        val selected = user.userId in state.selectedIds
        ListRow(user.userId.toString(), user to selected) {
          val checked = CheckBox(host)
            .apply {
              this.isChecked = selected
              this.isClickable = false
            }
          entry(user.displayName(), user.username, avatar(user.displayName(), user.avatarURL), checked) { presenter.toggleMember(user.userId) }
        }
      })
    }
    watch(presenter.creationResults) { group ->
      if (null == group) {
        notice(getString(R.string.request_error))
      } else {
        create.post {
          if (lifetime.isActive && isCurrentPage() && create.isAttachedToWindow) {
            val session = storage.notificationSession()
            finishThen {
              if (!isDestroyed && session.isNotBlank() && session == storage.notificationSession()) {
                navigate(Routes.groupDetailRoute(group))
              }
            }
          }
        }
      }
    }
    column()
      .apply {
        this.put(top(caption(R.string.create_group_title), ::back))
        this.put(name)
        this.put(members)
        this.grow(list)
        this.put(create)
      }
  }
}
