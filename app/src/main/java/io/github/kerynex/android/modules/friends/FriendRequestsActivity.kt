package io.github.kerynex.android.modules.friends

import android.view.View
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.PendingRequestData
import io.github.kerynex.android.modules.contacts.DirectoryList
import io.github.kerynex.android.widgets.*

internal class FriendRequestsActivity : BaseActivity(Routes.FRIEND_REQUESTS) {
  private lateinit var inbox: DirectoryList

  override fun onCreateView(): View = with(host) {
    val presenter = own(providers.friendRequests.get())
    inbox = DirectoryList(host, R.drawable.ic_ms_person_add, R.string.friend_requests_empty, retry = presenter::loadRequests)
    var shown = emptyList<PendingRequestData>()
    watch(presenter.decisionFailures) { notice(getString(R.string.request_error)) }
    watch(presenter.uiState) { state ->
      inbox.status(state.phase, state.items.isEmpty())
      if (shown == state.items) {
        return@watch
      }
      shown = state.items
      inbox.rows.submitRows(shown.map { request ->
        ListRow(request.requestId.toString(), request) {
          val controls = row()
            .apply {
              this.put(action(caption(R.string.friend_requests_reject)) { presenter.rejectRequest(request.requestId) })
              this.put(action(caption(R.string.friend_requests_accept), true) { presenter.acceptRequest(request.requestId) })
            }
          entry(getString(R.string.friend_request_user, request.fromUserId), request.message.orEmpty(), suffix = controls)
        }
      })
    }
    column()
      .apply {
        this.put(top(caption(R.string.friend_requests_title), ::back))
        this.grow(inbox.root)
      }
  }

  override fun onDestroy() {
    inbox.close()
    super.onDestroy()
  }
}
