package io.github.kerynex.android.modules.search

import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import io.github.kerynex.android.R
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.ktv.dpf
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*
import kotlin.math.roundToInt

internal class SearchActivity(
  private val usersFirst: Boolean,
  private val source: MessageSearchHeader? = null
) : BaseActivity(Routes.searchRoute(if (usersFirst) Routes.SEARCH_TAB_USERS else Routes.SEARCH_TAB_MESSAGES)) {
  override val drawsOwnTransition = null != source
  private lateinit var editor: EditText
  private lateinit var results: SearchResults
  private lateinit var animateSearch: (Float) -> Unit

  init {
    if (null != source) {
      origin = { source.pill }
    }
  }

  override fun onCreateView(): View = with(host) {
    val presenter = own(providers.search.get())
    if (usersFirst) {
      presenter.switchTab(SearchTab.USERS)
    }
    editor = field(if (usersFirst) R.string.contacts_search else R.string.search_placeholder)
      .apply {
        this.background = null
        this.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        this.styleSearchText()
        this.setOnEditorActionListener { _, action, _ ->
          if (EditorInfo.IME_ACTION_SEARCH == action) {
            this.hideIme()
            true
          } else {
            false
          }
        }
      }
    val close = iconButton(Glyph.CLOSE, R.string.chat_close_search) {
      if (editor.text.isEmpty()) {
        back()
      } else {
        editor.text.clear()
        focusSearch()
      }
    }.apply {
      this.setColorFilter(colors.onSurfaceVariant)
    }
    editor.doAfterTextChanged { text ->
      val description = if (text.isNullOrEmpty()) R.string.chat_close_search else R.string.search_clear
      close.run {
        contentDescription = getString(description)
        setTag(R.id.localized_description, description)
      }
      presenter.updateQuery(text.toString())
    }
    val surface = box(colors.surface, SEARCH_HEIGHT / 2)
    val pill = row().apply {
      this.background = surface
      this.isBaselineAligned = false
      this.put(editor, 0, MATCH_PARENT, 1f)
      this.put(close, 48.dpi, MATCH_PARENT)
    }
    results = SearchResults(host, presenter, usersFirst, { id, message ->
      editor.hideIme()
      presenter.remember(id)
      open(Routes.chatRoute(id, message))
    }) { user: ContactData ->
      editor.hideIme()
      contact(user.userId)?.let { presenter.remember(it, user) }
    }
    val root = column().apply {
      this.clipChildren = false
      this.isClickable = true
      this.addView(pill, LinearLayout.LayoutParams(MATCH_PARENT, SEARCH_HEIGHT.dpi).apply {
        this.setMargins(SEARCH_INSET.dpi, SEARCH_TOP.dpi, SEARCH_INSET.dpi, 0)
      })
      this.put(results.root, height = 0, weight = 1f, gap = 2)
    }
    animateSearch = { progress ->
      val remaining = 1f - progress
      val reveal = ((progress - .16f) / .84f).coerceIn(0f, 1f)
      root.setBackgroundColor(ColorUtils.setAlphaComponent(colors.background, (255 * progress).roundToInt()))
      surface.setColor(ColorUtils.blendARGB(colors.surfaceVariant, colors.surface, progress))
      pill.run {
        translationY = (source?.travel ?: 0f) * remaining
        elevation = 2.dpf * progress
      }
      close.run {
        alpha = progress
        rotation = -90f * remaining
        scaleX = .66f + .34f * progress
        scaleY = scaleX
      }
      results.root.run {
        alpha = reveal
        translationY = 24.dpf * (1f - reveal)
      }
    }
    // Restored pages, direct routes and disabled animations start in their final pose.
    animateSearch(1f)
    watch(presenter.uiState) { state ->
      results.render(state)
      if (state.friendRequestSent) {
        notice(getString(R.string.search_friend_request_sent))
        presenter.consumeFriendRequestSent()
      }
    }
    editor.post { focusSearch() }
    root
  }

  private fun focusSearch() {
    if (isCurrentPage() && editor.isShown && editor.requestFocus()) {
      WindowCompat.getInsetsController(host.window, editor).show(WindowInsetsCompat.Type.ime())
    }
  }

  override fun interceptBack(): Boolean {
    val ime = WindowInsetsCompat.Type.ime()
    if (true == ViewCompat.getRootWindowInsets(editor)?.isVisible(ime)) {
      WindowCompat.getInsetsController(host.window, editor).hide(ime)
      return true
    }
    return false
  }

  override fun onTransitionProgress(progress: Float, opening: Boolean) {
    source?.setExpansion(progress)
    animateSearch(progress)
  }

  override fun insets(value: WindowInsetsCompat, bars: Int, keyboard: Int): Int {
    results.setKeyboardInset((keyboard - bars).coerceAtLeast(0))
    return bars
  }

  override fun onDestroy() {
    results.close()
    super.onDestroy()
  }
}
