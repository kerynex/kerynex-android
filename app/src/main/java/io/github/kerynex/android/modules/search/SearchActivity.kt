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
  private val source: MessageSearchHeader? = null,
  private val bind: SearchActivity.(CoroutineScope) -> SearchContent
) : BaseActivity(route) {
  constructor(usersOnly: Boolean, source: MessageSearchHeader? = null) : this(
    route = Routes.searchRoute(if (usersOnly) Routes.SEARCH_TAB_USERS else Routes.SEARCH_TAB_MESSAGES),
    hint = if (usersOnly) R.string.contacts_search else R.string.search_placeholder,
    source = source,
    bind = { this.directory(usersOnly) }
  )

  override val drawsOwnTransition = null != source
  private lateinit var editor: EditText
  private lateinit var results: SearchContent
  private var animateSearch: ((Float) -> Unit)? = null

  init {
    if (null != source) {
      origin = { source.pill }
    }
  }

  override fun onCreateView(): View = with(host) {
    editor = field(hint)
      .apply {
        this.background = null
        this.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        if (withBack) {
          this.textSize = 18f
          this.pad(6, 0)
        } else {
          this.styleSearchText()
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
      .apply { this.setColorFilter(colors.onSurfaceVariant) }
    results = bind.invoke(this@SearchActivity, lifetime)
    editor.doAfterTextChanged { text ->
      val description = if (text.isNullOrEmpty()) R.string.chat_close_search else clearDescription
      close.run {
        contentDescription = getString(description)
        setTag(R.id.localized_description, description)
      }
      results.updateQuery(text.toString())
    }
    editor.post(focusOnEntry)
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
    val surface = box(colors.surface, SEARCH_HEIGHT / 2)
    val pill = row()
      .apply {
        this.background = surface
        this.isBaselineAligned = false
        this.put(editor, 0, MATCH_PARENT, 1f)
        this.put(close, 48.dpi, MATCH_PARENT)
      }
    val root = column()
      .apply {
        this.clipChildren = false
        this.isClickable = true
        this.addView(pill, LinearLayout.LayoutParams(MATCH_PARENT, SEARCH_HEIGHT.dpi)
          .apply {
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
    animateSearch?.invoke(1f)
    root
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
      openUser = { user: ContactData ->
        editor.hideIme()
        contact(user.userId)
          ?.let { presenter.remember(it, user) }
      }
    )
    watch(presenter.uiState, results::render)
    watch(presenter.contactNotices) { notice(getString(it)) }
    SearchContent(results.root, presenter::updateQuery, results::setKeyboardInset, results::close)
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

  private val focusOnEntry = Runnable {
    if (withBack && deferUntilTransitionEnds(::focusSearch)) {
      return@Runnable
    }
    focusSearch()
  }

  private fun focusSearch() {
    if (isCurrentPage() && editor.isShown && editor.requestFocus()) {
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
    source?.setExpansion(progress)
    animateSearch?.invoke(progress)
  }

  override fun insets(value: WindowInsetsCompat, bars: Int, keyboard: Int): Int {
    results.setKeyboardInset((keyboard - bars).coerceAtLeast(0))
    return bars
  }

  override fun onStop() {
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
