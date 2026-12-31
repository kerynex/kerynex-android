package io.github.kerynex.android.modules.search

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import io.github.kerynex.android.R
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.ConversationType
import io.github.kerynex.android.core.managers.RecentChat
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.conversations.displayTitle
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal class SearchResults(
  private val context: Context,
  private val presenter: SearchPresenter,
  private val requestFriend: (ContactData) -> Unit,
  private val openChat: (String, Long) -> Unit,
  private val openUser: (ContactData) -> Unit
) {
  val root = context.items()
  private var lastQuery = ""

  fun render(state: SearchUiState) {
    if (lastQuery != state.query) {
      lastQuery = state.query
      root.scrollToPosition(0)
    }
    val rows = when {
      state.usersOnly  -> userRows(state)
      state.showRecent -> recentRows(state)
      else             -> messageRows(state)
    }
    if (rows.isEmpty() && !state.isLoading) {
      val failed = null != state.error && state.query.isNotBlank()
      val hint = when {
        failed                -> R.string.search_failed
        state.showRecent      -> R.string.search_hint_messages
        state.query.isBlank() -> R.string.search_hint
        state.usersOnly       -> R.string.search_no_results
        else                  -> R.string.search_no_messages
      }
      if (failed) {
        root.emptyState(R.drawable.ic_ms_search_off, hint, R.string.retry, action = presenter::retrySearch)
      } else {
        root.emptyState(R.drawable.ic_ms_search_off, hint)
      }
    }
    root.showLoading(rows.isEmpty() && state.isLoading)
    root.showRows(rows)
  }

  private fun recentRows(state: SearchUiState) = buildList {
    if (state.recent.isNotEmpty()) {
      add(ListRow("recent", Unit) { recentHeading() })
      state.recent.forEach { add(chatRow(it)) }
    }
  }

  private fun recentHeading() = with(context) {
    row()
      .apply {
        this.setBackgroundColor(colors.surfaceVariant)
        this.setPaddingRelative(16.dpi, 0, 4.dpi, 0)
        this.grow(label(caption(R.string.search_recent), 14, colors.onSurfaceVariant, true))
        this.put(label(caption(R.string.search_clear_all), 14, colors.onSurfaceVariant)
          .apply {
            this.gravity = Gravity.CENTER
            this.press(action = presenter::clearRecent)
            this.pad(12, 8)
          }, WRAP_CONTENT)
      }
  }

  private fun chatRow(result: RecentChat) = ListRow("chat" + result.id, result) {
    with(context) {
      val title = result.chat?.displayTitle(context) ?: checkNotNull(result.user)
        .displayName()
      val detail = when {
        ConversationType.CONVERSATION_TYPE_GROUP == result.chat?.conversationType -> getString(R.string.search_group_chat)
        !result.user?.username.isNullOrBlank()                                    -> result.user?.username.orEmpty()
        else                                                                      -> getString(R.string.search_private_chat)
      }
      val face = avatar(title, result.chat?.avatarURL ?: result.user?.avatarURL, 48)
      column()
        .apply {
          this.put(entry(title, detail, face) { openChat(result.id, 0L) }
            .apply { this.pad(12, 8) })
          this.put(View(context)
            .apply { this.setBackgroundColor(colors.outlineVariant) }, height = 1)
            .let { line -> (line.layoutParams as android.widget.LinearLayout.LayoutParams).marginStart = 72.dpi }
        }
    }
  }

  private fun userRows(state: SearchUiState) = state.visibleUsers
    .map { user ->
      val action = state.actionFor(user)
      ListRow("user" + user.userId, user to action) {
        with(context) {
          val add = when (action) {
            SearchAdd.REQUEST -> iconButton(Glyph.ADD, R.string.search_add_friend) { requestFriend(user) }
            SearchAdd.SENDING -> loadingIndicator()
            SearchAdd.SENT    -> label(caption(R.string.search_request_pending), 14, colors.onSurfaceVariant)
            SearchAdd.HIDDEN  -> null
          }
          val title = user.displayName()
          entry(title, user.username.asHandle(), avatar(title, user.avatarURL), add) { openUser(user) }
        }
      }
    }

  private fun messageRows(state: SearchUiState) = buildList {
    state.messageResults.forEach { message ->
      add(ListRow(message.conversationId + "-" + message.messageId, message) {
        with(context) {
          entry(message.textSnippet, getString(R.string.chat_user_fallback, message.senderId), renderEmoji = true) {
            openChat(message.conversationId, message.messageId)
          }
        }
      })
    }
    if (state.messageResults.isNotEmpty() && state.hasMoreMessages) {
      add(ListRow("more", state.isLoading to state.error) {
        if (state.isLoading) {
          context.loadingIndicator()
        } else {
          val title = if (null != state.error) {
            R.string.conversations_load_more_retry
          } else {
            R.string.chat_search_more
          }
          context.action(context.caption(title), click = presenter::loadMoreMessages)
        }
      })
    }
  }

  fun setKeyboardInset(bottom: Int) {
    root.setKeyboardInset(bottom)
  }

  fun close() {
    root.adapter = null
  }
}
