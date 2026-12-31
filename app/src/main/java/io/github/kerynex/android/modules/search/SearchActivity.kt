package io.github.kerynex.android.modules.search

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

internal class SearchContent(
  val root: View,
  val updateQuery: (String) -> Unit,
  val setKeyboardInset: (Int) -> Unit,
  val close: () -> Unit
)

internal class SearchActivity(
  route: String,
  private val hint: Int,
  private val clearDescription: Int = R.string.search_clear,
  private val withBack: Boolean = false,
  private val bind: SearchActivity.(CoroutineScope) -> SearchContent
) : BaseActivity(route) {
  constructor(usersOnly: Boolean) : this(
    route = Routes.searchRoute(if (usersOnly) Routes.SEARCH_TAB_USERS else Routes.SEARCH_TAB_MESSAGES),
    hint = if (usersOnly) R.string.contacts_search else R.string.search_placeholder,
    bind = { this.directory(usersOnly) }
  )

  override val drawsOwnTransition = Routes.searchRoute() == route || Routes.AGENT_SEARCH == route

  override fun linearTransitionMillis(opening: Boolean): Long? = when {
    !drawsOwnTransition -> null
    opening             -> HomeSearchLayout.OPEN_MILLIS
    else                -> HomeSearchLayout.CLOSE_MILLIS
  }

  private var focusPending = true
  private var started = false
  private lateinit var editor: EditText
  private lateinit var results: SearchContent
  private var homeSearch: HomeSearchLayout? = null

  override fun onCreateView(): View = with(host) {
    editor = field(hint)
      .apply {
        this.background = null
        this.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        when {
          drawsOwnTransition -> {
            this.textSize = 18f
            this.includeFontPadding = false
            this.minHeight = 0
            this.setPaddingRelative(24.dpi, 0, 0, 0)
          }
          withBack           -> {
            this.textSize = 18f
            this.pad(6, 0)
          }
          else               -> {
            this.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            this.includeFontPadding = false
            this.minHeight = 0
            this.typeface = Typeface.DEFAULT
            this.compoundDrawablePadding = 14.dpi
            this.setCompoundDrawablesRelativeWithIntrinsicBounds(symbol(Glyph.SEARCH, colors.onSurfaceVariant), null, null, null)
            this.setPaddingRelative(14.dpi, 0, 0, 0)
          }
        }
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
    }
    results = bind.invoke(this@SearchActivity, lifetime)
    editor.doAfterTextChanged { text ->
      val description = if (text.isNullOrEmpty()) R.string.chat_close_search else clearDescription
      close.run {
        contentDescription = getString(description)
        setTag(R.id.localized_description, description)
      }
      results.updateQuery(text.toString())
    }
    if (drawsOwnTransition) {
      val layout = HomeSearchLayout(editor, close, results.root)
      homeSearch = layout
      return@with layout.root
    }
    close.setColorFilter(colors.onSurfaceVariant)
    if (withBack) {
      return@with column()
        .apply {
          this.setBackgroundColor(colors.surface)
          this.put(navigationRow()
            .apply {
              this.putBack(action = ::back)
              this.grow(editor)
              this.put(close)
            })
          this.grow(results.root)
        }
    }
    // Contacts opens directly into its standalone user search field.
    val pill = row()
      .apply {
        this.background = box(colors.elevatedSurface, 22)
        this.elevation = ACTION_BAR_ELEVATION.dpf
        this.isBaselineAligned = false
        this.put(editor, 0, MATCH_PARENT, 1f)
        this.put(close, 48.dpi, MATCH_PARENT)
      }
    column()
      .apply {
        this.clipChildren = false
        this.isClickable = true
        this.setBackgroundColor(colors.background)
        this.addView(pill, LinearLayout.LayoutParams(MATCH_PARENT, 44.dpi)
          .apply {
            this.setMargins(12.dpi, 8.dpi, 12.dpi, 0)
          })
        this.put(results.root, height = 0, weight = 1f, gap = 2)
      }
  }

  private fun directory(usersOnly: Boolean): SearchContent = with(host) {
    val presenter = own(providers.search.get())
    presenter.start(usersOnly = usersOnly)
    val results = SearchResults(
      host, presenter,
      requestFriend = { result ->
        editor.hideIme()
        contactEditor(
          present = this@SearchActivity::show,
          title = getString(R.string.friend_request_to, result.displayName()),
          hint = R.string.friend_request_greeting,
          maximum = 200,
          positive = R.string.chat_send
        ) { greeting ->
          if (isCurrentPage()) {
            presenter.add(result, greeting)
          }
        }
      },
      openChat = { id, message ->
        editor.hideIme()
        presenter.remember(id)
        open(Routes.chatRoute(id, message))
      },
      openUser = { user: ContactData -> openContact(user.userId) }
    )
    watch(presenter.uiState, results::render)
    watch(presenter.contactNotices) { notice(getString(it)) }
    SearchContent(results.root, presenter::updateQuery, results::setKeyboardInset, results::close)
  }

  internal fun openContact(id: Int) {
    if (isCurrentPage()) {
      editor.hideIme()
      contact(id)
    }
  }

  internal fun <T> observe(state: Flow<T>, render: (T) -> Unit) = watch(state, render)

  internal var query: String
    get() = editor.text.toString()
    set(value) {
      editor.run {
        setText(value)
        setSelection(text.length)
      }
    }

  internal fun finishSearch(deliver: () -> Unit = {}) {
    if (isCurrentPage()) {
      editor.hideIme()
      // pop() resumes the original caller synchronously, including after stack restoration.
      if (finish()) {
        deliver()
      }
    }
  }

  override fun onStart() {
    super.onStart()
    started = true
    if (focusPending) {
      editor.post(focusOnEntry)
    }
  }

  private val focusOnEntry = Runnable {
    if (!started || !isCurrentPage()) {
      return@Runnable
    }
    if ((withBack || drawsOwnTransition) && deferUntilTransitionEnds(::focusSearch)) {
      return@Runnable
    }
    focusSearch()
  }

  private fun focusSearch() {
    if (!started || !isCurrentPage() || host.isFinishing || host.isDestroyed || !editor.isShown) {
      return
    }
    if (editor.requestFocus()) {
      focusPending = false
      WindowCompat.getInsetsController(host.window, editor)
        .show(WindowInsetsCompat.Type.ime())
    }
  }

  override fun interceptBack(): Boolean {
    val ime = WindowInsetsCompat.Type.ime()
    if (ViewCompat.getRootWindowInsets(editor)?.isVisible(ime) ?: false) {
      WindowCompat.getInsetsController(host.window, editor)
        .hide(ime)
      return true
    }
    return false
  }

  override fun onTransitionProgress(progress: Float, opening: Boolean) {
    homeSearch?.setProgress(progress, opening)
  }

  override fun insets(value: WindowInsetsCompat, bars: Int, keyboard: Int): Int {
    results.setKeyboardInset((keyboard - bars).coerceAtLeast(0))
    return bars
  }

  override fun onStop() {
    started = false
    editor.removeCallbacks(focusOnEntry)
    if (editor.hasFocus()) {
      editor.hideIme()
    }
    super.onStop()
  }

  override fun onDestroy() {
    results.close()
    super.onDestroy()
  }
}
