package io.github.kerynex.android.modules.search

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import androidx.core.view.isVisible
import androidx.viewpager2.widget.ViewPager2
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
  private val usersFirst: Boolean,
  private val openChat: (String, Long) -> Unit,
  private val openUser: (ContactData) -> Unit
) {
  private val recent = context.items()
  private val messages = context.items()
  private val users = context.items()
  private val pager = ViewPager2(context)
  private val selection = object : ViewPager2.OnPageChangeCallback() {
    override fun onPageSelected(position: Int) {
      presenter.switchTab(if (0 == position) SearchTab.MESSAGES else SearchTab.USERS)
    }
  }
  private val messageTab = context.action(context.caption(R.string.search_tab_messages)) { pager.setCurrentItem(0, true) }
  private val userTab = context.action(context.caption(R.string.search_tab_users)) { pager.setCurrentItem(1, true) }
  private val tabs = context.row().apply {
    this.grow(messageTab)
    this.grow(userTab)
  }
  val root = context.column().apply {
    this.grow(recent)
    this.put(tabs)
    this.grow(pager)
  }
  private var lastQuery = ""

  init {
    pager.run {
      adapter = TabAdapter(listOf(lazy { messages }, lazy { users }))
      setCurrentItem(if (usersFirst) 1 else 0, false)
      registerOnPageChangeCallback(selection)
    }
  }

  fun render(state: SearchUiState) = with(context) {
    val browsing = !usersFirst && state.query.isBlank()
    recent.isVisible = browsing
    tabs.isVisible = !browsing
    pager.isVisible = !browsing
    if (browsing) {
      users.showLoading(false)
      messages.showLoading(false)
      recent.showRows(buildList {
        if (state.recent.isNotEmpty()) {
          add(ListRow("recent", Unit) { recentHeading() })
          state.recent.forEach { add(chatRow(it)) }
        }
      })
      return@with
    }
    val people = SearchTab.USERS == state.activeTab
    messageTab.setTextColor(if (people) colors.secondary else colors.primary)
    userTab.setTextColor(if (people) colors.primary else colors.secondary)
    val list = if (people) users else messages
    val other = if (people) messages else users
    other.showLoading(false)
    if (lastQuery != state.query) {
      lastQuery = state.query
      other.showRows(emptyList())
      list.scrollToPosition(0)
    }
    val rows = if (people) userRows(state) else messageRows(state)
    if (rows.isEmpty() && !state.isLoading) {
      val failed = null != state.error && state.query.isNotBlank()
      val hint = when {
        failed                -> R.string.search_failed
        state.query.isBlank() -> if (people) R.string.search_hint else R.string.search_hint_messages
        people                -> R.string.search_no_results
        else                  -> R.string.search_no_messages
      }
      if (failed) {
        list.emptyState(R.drawable.ic_ms_search_off, hint, R.string.retry, action = presenter::retrySearch)
      } else {
        list.emptyState(R.drawable.ic_ms_search_off, hint)
      }
    }
    list.showLoading(rows.isEmpty() && state.isLoading)
    list.showRows(rows)
  }

  private fun recentHeading() = with(context) {
    row().apply {
      this.setBackgroundColor(colors.surfaceVariant)
      this.setPaddingRelative(16.dpi, 0, 4.dpi, 0)
      this.grow(label(caption(R.string.search_recent), 14, colors.onSurfaceVariant, true))
      this.put(label(caption(R.string.search_clear_all), 14, colors.onSurfaceVariant).apply {
        this.gravity = Gravity.CENTER
        this.press(action = presenter::clearRecent)
        this.pad(12, 8)
      }, WRAP_CONTENT)
    }
  }

  private fun chatRow(result: RecentChat) = ListRow("chat" + result.id, result) {
    with(context) {
      val title = result.chat?.displayTitle(context) ?: checkNotNull(result.user).displayName()
      val detail = when {
        ConversationType.CONVERSATION_TYPE_GROUP == result.chat?.conversationType -> getString(R.string.search_group_chat)
        !result.user?.username.isNullOrBlank()                                    -> result.user?.username.orEmpty()
        else                                                                      -> getString(R.string.search_private_chat)
      }
      val face = avatar(title, result.chat?.avatarURL ?: result.user?.avatarURL, 48)
      column().apply {
        this.put(entry(title, detail, face) { openChat(result.id, 0L) }.apply { this.pad(12, 8) })
        this.put(View(context).apply { this.setBackgroundColor(colors.outlineVariant) }, height = 1)
          .let { line -> (line.layoutParams as android.widget.LinearLayout.LayoutParams).marginStart = 72.dpi }
      }
    }
  }

  private fun userRows(state: SearchUiState) = state.userResults.map { user ->
    val friend = user.userId in state.contactIds
    ListRow("user" + user.userId, user to friend) {
      with(context) {
        val add = if (friend) null else iconButton(Glyph.ADD, R.string.search_add_friend) { presenter.sendFriendRequest(user.userId) }
        entry(user.displayName(), user.username, avatar(user.displayName(), user.avatarURL), add) { openUser(user) }
      }
    }
  }

  private fun messageRows(state: SearchUiState) = buildList {
    state.conversations.forEach { chat -> add(chatRow(RecentChat(chat.conversationId, chat, null))) }
    state.messageResults.forEach { message ->
      add(ListRow(message.conversationId + "-" + message.messageId, message) {
        with(context) {
          entry(message.textSnippet, getString(R.string.chat_user_fallback, message.senderId)) {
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
          val title = if (null != state.error) R.string.conversations_load_more_retry else R.string.chat_search_more
          context.action(context.caption(title), click = presenter::loadMoreMessages)
        }
      })
    }
  }

  fun setKeyboardInset(bottom: Int) {
    recent.setKeyboardInset(bottom)
    messages.setKeyboardInset(bottom)
    users.setKeyboardInset(bottom)
  }

  fun close() {
    pager.run {
      unregisterOnPageChangeCallback(selection)
      adapter = null
    }
  }
}
