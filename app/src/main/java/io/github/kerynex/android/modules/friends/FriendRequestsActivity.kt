package io.github.kerynex.android.modules.friends

import android.view.Gravity
import android.view.View
import io.github.kerynex.android.R
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.PendingFriendRequest
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.contacts.DirectoryList
import io.github.kerynex.android.modules.contacts.DirectoryPhase
import io.github.kerynex.android.modules.profile.UserProfileActivity
import io.github.kerynex.android.widgets.*

internal class FriendRequestsActivity : BaseActivity(Routes.FRIEND_REQUESTS) {
  private lateinit var inbox: DirectoryList
  private val presenter by lazy { own(providers.friendRequests.get()) }

  override fun onCreateView(): View = with(host) {
    inbox = DirectoryList(host, R.drawable.ic_ms_person_add, R.string.friend_requests_empty, retry = presenter::loadRequests)
    watch(presenter.decisionFailures) { notice(getString(it)) }
    watch(presenter.uiState) { state ->
      val more = null != state.page.next
      inbox.status(state.phase, state.items.isEmpty() && !more)
      inbox.rows.submitRows(buildList {
        state.items.forEach { item ->
          val id = item.request.requestId
          val busy = id in state.answering
          add(ListRow(id.toString(), item to busy) { requestRow(item, busy) })
        }
        if (more) {
          add(ListRow("more", state.page) {
            when (state.page.phase) {
              DirectoryPhase.LOADING -> loadingIndicator()
              DirectoryPhase.FAILED  -> action(caption(R.string.conversations_load_more_retry), click = presenter::loadMore)
              DirectoryPhase.READY   -> action(caption(R.string.friend_requests_more), click = presenter::loadMore)
            }
          })
        }
      })
    }
    column()
      .apply {
        this.put(top(caption(R.string.friend_requests_title), ::back))
        this.grow(inbox.root)
      }
  }

  private fun requestRow(item: PendingFriendRequest, busy: Boolean): View = with(host) {
    val request = item.request
    val user = item.sender
    val name = user?.displayName() ?: getString(R.string.friend_request_user, request.fromUserId)
    column()
      .apply {
        this.put(entry(name, user?.username.orEmpty()
          .asHandle(), avatar(name, user?.avatarURL)) {
          presentActivity(if (null == user) UserProfileActivity(request.fromUserId) else UserProfileActivity(user))
        })
        request.message?.let { greeting ->
          this.put(label(greeting)
            .apply { this.setPaddingRelative(16.dpi, 0, 16.dpi, 4.dpi) })
        }
        this.put(row()
          .apply {
            this.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            this.setPaddingRelative(16.dpi, 0, 16.dpi, 12.dpi)
            if (busy) {
              this.put(loadingIndicator(), 48.dpi, 48.dpi)
            } else {
              this.put(action(caption(R.string.friend_requests_reject)) { presenter.rejectRequest(request.requestId) })
              this.put(action(caption(R.string.friend_requests_accept), true) { presenter.acceptRequest(request.requestId) }, gap = 8)
            }
          })
      }
  }

  override fun onDestroy() {
    inbox.close()
    super.onDestroy()
  }
}
