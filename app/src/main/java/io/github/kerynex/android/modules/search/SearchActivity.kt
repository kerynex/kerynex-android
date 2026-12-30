package io.github.kerynex.android.modules.search

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import androidx.core.widget.doAfterTextChanged
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*

private fun Context.searchPillContent() = label(caption(R.string.search_placeholder), 16, colors.onSurfaceVariant)
  .single()
  .apply {
    this.gravity = Gravity.START or Gravity.CENTER_VERTICAL
    this.compoundDrawablePadding = 14.dpi
    setCompoundDrawablesRelativeWithIntrinsicBounds(symbol(Glyph.SEARCH, colors.onSurfaceVariant), null, null, null)
    pad(18, 8)
  }

internal class MessageSearchHeader(context: Context) {
  private val brand = context.label(context.caption(R.string.app_name), 22, context.colors.primary)
    .single()
    .apply {
      this.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      this.maxWidth = 132.dpi
    }
  val pill = context.searchPillContent()
  val root = context.row()
    .apply {
      this.isBaselineAligned = false
      this.clipToPadding = false
      pad(16, 8)
      put(brand, WRAP_CONTENT)
      put(pill, width = 0, height = 54.dpi, weight = 1f, gap = 12)
    }

  // Measure from the actual leading edge so font scaling and RTL keep both hints aligned.
  val offset: Int
    get() {
      val start = if (View.LAYOUT_DIRECTION_RTL == root.layoutDirection) root.width - pill.right else pill.left
      return (start - root.paddingStart).coerceAtLeast(0)
    }

  fun setExpansion(progress: Float) {
    val fade = (progress / .25f).coerceIn(0f, 1f)
    val distance = if (View.LAYOUT_DIRECTION_RTL == root.layoutDirection) 16.dpf else -16.dpf
    brand.run {
      alpha = 1f - fade
      translationX = distance * fade
    }
  }
}

internal class SearchActivity(
  private val usersFirst: Boolean,
  private val source: MessageSearchHeader? = null
) : BaseActivity(Routes.searchRoute(if (usersFirst) Routes.SEARCH_TAB_USERS else Routes.SEARCH_TAB_MESSAGES)) {
  private lateinit var animateSearch: (Float) -> Unit

  init {
    if (null != source) {
      origin = { source.pill }
    }
  }

  override fun onTransitionProgress(progress: Float, opening: Boolean) {
    source?.setExpansion(progress)
    animateSearch(progress)
  }

  override fun onCreateView(): View = with(host) {
    pillTransition = true
    val presenter = own(providers.search.get())
    if (usersFirst) {
      presenter.switchTab(SearchTab.USERS)
    }
    val search = field(R.string.search_placeholder)
      .apply {
        this.background = null
        this.includeFontPadding = false
        this.imeOptions = EditorInfo.IME_ACTION_SEARCH
        pad(0, 0)
      }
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
    val toolbar = navigationRow()
    val arrow = toolbar.putBack(action = ::back)
    val clear = iconButton(Glyph.CLOSE, R.string.search_clear) { search.text.clear() }
    val prompt = searchPillContent()
      .apply {
        this.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        this.alpha = 0f
      }
    val header = FrameLayout(host)
      .apply {
        toolbar.run {
          grow(search)
          put(clear, 46.dpi, 46.dpi)
        }
        addView(toolbar, MATCH_PARENT, TOP_BAR_HEIGHT.dpi)
        addView(prompt, FrameLayout.LayoutParams(MATCH_PARENT, 54.dpi, Gravity.START or Gravity.CENTER_VERTICAL)
          .apply {
            this.marginStart = 16.dpi + (source?.offset ?: 0)
            this.marginEnd = 16.dpi
          })
      }
    val results = column()
      .apply {
        put(row()
          .apply {
            grow(messages)
            grow(usersTab)
          })
        grow(list)
      }
    val root = column()
      .apply {
        put(header, height = 70.dpi)
        grow(results)
      }
    animateSearch = { progress ->
      // Use both measured text edges so the two hints coincide throughout the crossfade.
      val shift = if (View.LAYOUT_DIRECTION_RTL == root.layoutDirection) {
        (prompt.right - prompt.compoundPaddingStart) - (search.right - search.compoundPaddingStart)
      } else {
        (prompt.left + prompt.compoundPaddingStart) - (search.left + search.compoundPaddingStart)
      }
      val vertical = (header.height - toolbar.height) / 2f
      toolbar.translationY = vertical * (1f - progress)
      prompt.translationY = -vertical * progress
      val controls = ((progress - 0.08f) / 0.45f).coerceIn(0f, 1f)
      val content = ((progress - 0.28f) / 0.58f).coerceIn(0f, 1f)
      root.setBackgroundColor(ColorUtils.blendARGB(colors.surfaceVariant, colors.background, progress))
      prompt.run {
        alpha = 1f - controls
        translationX = -shift * progress
      }
      search.run {
        alpha = controls
        translationX = shift * (1f - progress)
      }
      arrow.run {
        alpha = controls
        translationX = shift * (1f - progress)
      }
      clear.alpha = controls
      results.run {
        alpha = content
        translationY = 12.dpf * (1f - content)
      }
    }
    root
  }
}
