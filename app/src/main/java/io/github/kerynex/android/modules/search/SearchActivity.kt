package io.github.kerynex.android.modules.search

import android.view.View
import androidx.core.widget.doAfterTextChanged
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*

internal class SearchActivity(private val usersFirst: Boolean) : BaseActivity(Routes.searchRoute(if (usersFirst) Routes.SEARCH_TAB_USERS else Routes.SEARCH_TAB_MESSAGES)) {
  override fun onCreateView(): View = with(host) {
    val presenter = own(providers.search.get())
    if (usersFirst) {
      presenter.switchTab(SearchTab.USERS)
    }
    val search = field(R.string.search_placeholder)
    search.post {
      fun focus() {
        if (search.isShown && search.requestFocus()) {
          getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            ?.showSoftInput(search, 0)
        }
      }
      if (!deferUntilTransitionEnds(::focus)) {
        focus()
      }
    }
    search.doAfterTextChanged { presenter.updateQuery(it.toString()) }
    val list = items()
    val messages = action(caption(R.string.search_tab_messages)) { presenter.switchTab(SearchTab.MESSAGES) }
    val usersTab = action(caption(R.string.search_tab_users)) { presenter.switchTab(SearchTab.USERS) }
    watch(presenter.uiState) { state ->
      val users = SearchTab.USERS == state.activeTab
      messages.setTextColor(if (users) colors.secondary else colors.primary)
      usersTab.setTextColor(if (users) colors.primary else colors.secondary)
      if (state.friendRequestSent) {
        notice(getString(R.string.search_friend_request_sent))
        presenter.consumeFriendRequestSent()
      }
      list.showRows(buildList {
        if (users) {
          state.userResults.forEach { user ->
            val friend = user.userId in state.contactIds
            add(ListRow("user" + user.userId, user to friend) {
              val add = if (friend) null else iconButton(Glyph.ADD, R.string.search_add_friend) { presenter.sendFriendRequest(user.userId) }
              entry(user.displayName(), user.username, avatar(user.displayName(), user.avatarURL), add) { contact(user.userId) }
            })
          }
        } else {
          state.messageResults.forEach { message ->
            add(ListRow(message.conversationId + "-" + message.messageId, message) {
              entry(message.textSnippet, getString(R.string.chat_user_fallback, message.senderId)) {
                search.hideIme()
                open(Routes.chatRoute(message.conversationId, message.messageId))
              }
            })
          }
          if (state.messageResults.isNotEmpty() && state.hasMoreMessages) {
            add(ListRow("more", Unit) { action(caption(R.string.chat_search_more), click = presenter::loadMoreMessages) })
          }
        }
        if (isEmpty() || state.isLoading || null != state.error) {
          val hint = when {
            state.isLoading       -> R.string.loading
            null != state.error   -> R.string.search_failed
            state.query.isBlank() -> if (users) R.string.search_hint else R.string.search_hint_messages
            users                 -> R.string.search_no_results
            else                  -> R.string.search_no_messages
          }
          list.emptyState(R.drawable.ic_ms_search_off, hint)
        }
      })
    }
    column()
      .apply {
        put(row()
          .apply {
            put(iconButton(Glyph.BACK, R.string.back, ::back))
            grow(search)
            put(iconButton(Glyph.CLOSE, R.string.search_clear) { search.text.clear() })
          })
        put(row()
          .apply {
            grow(messages)
            grow(usersTab)
          })
        grow(list)
      }
  }
}
