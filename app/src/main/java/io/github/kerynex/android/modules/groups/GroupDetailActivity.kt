package io.github.kerynex.android.modules.groups

import io.github.kerynex.android.ktv.dpi
import android.app.AlertDialog
import android.content.Intent
import android.view.View
import io.github.kerynex.android.core.MemberRole
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*

internal class GroupDetailActivity(private val groupID: Int) : BaseActivity(Routes.groupDetailRoute(groupID)) {
  private val presenter by lazy { own(providers.groupDetail.create(groupID)) }
  private lateinit var list: RecyclerListView
  private var mediaEnabled = false
  private var leaving = false
  private val finishExit = Runnable {
    leaving = false
    if (lifetime.isActive && isCurrentPage() && list.isAttachedToWindow) {
      back()
    }
  }

  override fun onCreateView(): View = with(host) {
    list = items()
      .apply {
        this.adapter = RowsAdapter()
        this.showLoading(true)
      }
    watch(presenter.uiState, ::render)
    watch(presenter.muteNotices) { notice(getString(it)) }
    watch(client.get().features) {
      mediaEnabled = it?.media ?: false
      render(presenter.uiState.value)
    }
    watch(presenter.groupExited) { if (it) { leave() } }
    column()
      .apply {
        this.put(top(caption(R.string.group_details), ::back))
        this.grow(list)
      }
  }

  private fun leave() {
    if (!leaving) {
      leaving = list.post(finishExit)
    }
  }

  override fun onStop() {
    list.removeCallbacks(finishExit)
    leaving = false
    super.onStop()
  }

  private fun render(state: GroupDetailUiState) = with(host) {
    if (state.leftGroup) {
      leave()
      return@with
    }
    val group = state.group
    val rows = buildList {
      if (null != group) {
        val owner = GroupDetailActionPolicy.canEditGroupInfo(group, state.currentUserId, state.members)
        if (null != state.error) {
          add(ListRow("status", state.error) {
            action(caption(R.string.request_error), click = presenter::loadGroupDetail)
          })
        }
        add(ListRow("group", group) { entry(group.name, group.description, avatar(group.name, group.avatarURL, 60)) })
        add(ListRow("mute", state.muted to state.updatingMute) {
          val current = state.muted
          val control = when {
            state.updatingMute -> loadingIndicator()
            null == current    -> action(caption(R.string.retry)) { presenter.updateMute(null) }
            else               -> androidx.appcompat.widget.SwitchCompat(host)
              .apply {
                this.isChecked = current
                this.isClickable = false
                this.isFocusable = false
              }
          }
          entry(caption(R.string.profile_mute), suffix = control) {
            if (!state.updatingMute) {
              presenter.updateMute(current?.not())
            }
          }
        })
        if (owner) {
          add(ListRow("name", group.name) { entry(caption(R.string.group_name), group.name) { edit(true, group.name) } })
          add(ListRow("description", group.description) { entry(caption(R.string.group_description), group.description) { edit(false, group.description) } })
          if (mediaEnabled) {
            add(ListRow("avatar", state.isSavingAvatar) { action(caption(R.string.group_update_avatar), click = ::avatarPicker) })
          }
        }
        if (GroupDetailActionPolicy.canInviteMembers(group, state.currentUserId, state.members)) {
          add(ListRow("invite", state.isInviting) {
            action(getString(if (state.isInviting) R.string.invite_processing else R.string.invite_title)) { invite(presenter.uiState.value) }
          })
        }
        add(ListRow("count", state.members.size) { section(getString(R.string.group_members, state.members.size)) })
        state.members.forEach { member ->
          val user = state.memberProfiles[member.userId]
          val name = user?.displayName() ?: member.displayName.ifBlank { getString(R.string.group_user_fallback, member.userId) }
          val role = when (member.role) {
            MemberRole.MEMBER_ROLE_ADMIN -> R.string.group_role_admin
            MemberRole.MEMBER_ROLE_OWNER -> R.string.group_role_owner
            else                         -> R.string.group_role_member
          }
          val remove = GroupDetailActionPolicy.canRemoveMember(group, state.currentUserId, member)
          add(ListRow("member" + member.userId, Triple(member, user, remove)) {
            val end = if (!remove) null else iconButton(Glyph.CLOSE, R.string.group_remove_member) {
              confirm(R.string.group_remove_member_confirm_title, getString(R.string.group_remove_member_confirm_message, name)) { presenter.removeMember(member) }
            }
            entry(name, getString(role), avatar(name, user?.avatarURL), end) { contact(member.userId) }
          })
        }
        val dissolve = GroupExitAction.DISSOLVE == GroupDetailActionPolicy.exitAction(group, state.currentUserId)
        add(ListRow("exit", state.isExiting to dissolve) {
          action(getString(if (dissolve) R.string.group_dissolve else R.string.group_leave)) {
            confirm(if (dissolve) R.string.group_dissolve_confirm_title else R.string.group_leave_confirm_title,
              getString(if (dissolve) R.string.group_dissolve_confirm_message else R.string.group_leave_confirm_message), presenter::exitGroup)
          }
            .apply {
              this.setTextColor(colors.error)
              this.isEnabled = !state.isExiting
            }
        })
      }
    }
    if (rows.isNotEmpty()) {
      list.showRows(rows)
    } else if (!state.isLoading) {
      list.emptyState(R.drawable.ic_ms_groups, R.string.request_error, R.string.retry, action = presenter::loadGroupDetail)
    }
    list.showLoading(state.isLoading && rows.isEmpty())
  }

  private fun edit(name: Boolean, value: String) = with(host) {
    val label = if (name) R.string.group_name else R.string.group_description
    val field = field(label)
    field.setText(value)
    show(
      AlertDialog.Builder(host)
        .setTitle(label)
        .setView(field)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.save) { _, _ ->
          val text = field.text.toString()
            .trim()
          if (name) {
            presenter.updateGroupName(text)
          } else {
            presenter.updateGroupDescription(text)
          }
        }
    )
  }

  private fun invite(state: GroupDetailUiState) = with(host) {
    val members = state.members.map { it.userId }
      .toSet()
    val available = state.contacts.filterNot { it.userId in members }
    if (available.isEmpty()) {
      notice(getString(R.string.invite_all_added))
      return@with
    }
    val selected = mutableSetOf<Int>()
    val choices = items()
    choices.showRows(available.map { user ->
      ListRow(user.userId.toString(), user) {
        android.widget.CheckBox(host)
          .apply {
            this.text = user.displayName()
            this.minHeight = 52.dpi
            this.isChecked = user.userId in selected
            this.setOnCheckedChangeListener { _, checked ->
              if (checked) {
                selected.add(user.userId)
              } else {
                selected.remove(user.userId)
              }
            }
          }
      }
    })
    show(
      AlertDialog.Builder(host)
        .setTitle(R.string.invite_title)
        .setView(choices)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.invite_action) { _, _ -> presenter.inviteMembers(selected.toList()) }
    )
  }

  private fun avatarPicker() {
    host.launch(this, Intent(Intent.ACTION_OPEN_DOCUMENT)
      .setType("image/*")) { result ->
      val uri = result?.data ?: return@launch
      lifetime.launch {
        try {
          val resolver = host.contentResolver
          val (bytes, type) = withContext(Dispatchers.IO) {
            val data = requireNotNull(resolver.openInputStream(uri))
              .use { it.readBytes() }
            data to (resolver.getType(uri) ?: "image/jpeg")
          }
          presenter.updateGroupAvatar(bytes, "group." + type.substringAfter('/'), type)
        } catch (x: Throwable) {
          ensureActive()
          host.notice(host.getString(R.string.request_error))
        }
      }
    }
  }
}
