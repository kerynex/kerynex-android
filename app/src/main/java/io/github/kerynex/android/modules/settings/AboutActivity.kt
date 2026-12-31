package io.github.kerynex.android.modules.settings

import io.github.kerynex.android.ktv.dpi
import android.view.View
import android.widget.*
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import io.github.kerynex.android.BuildConfig
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*

internal class AboutActivity : BaseActivity(Routes.ABOUT) {
  private lateinit var root: LinearLayout
  private var selection: String? = null
  private var browser = false
  private var filter = ""
  private var reading: Job? = null

  override fun onCreateView(): View {
    root = host.column()
    display()
    return root
  }

  override fun interceptBack(): Boolean {
    if (!browser) {
      return false
    }
    if (null != selection) {
      selection = null
    } else {
      browser = false
    }
    display()
    return true
  }

  private fun display(): Unit = with(host) {
    reading?.cancel()
    root.removeAllViews()
    val selected = selection
    root.put(top(selected ?: getString(if (browser) R.string.about_notices else R.string.about_title), {
      if (!interceptBack()) {
        back()
      }
    }))
    if (!browser) {
      root.put(ImageView(host)
        .apply {
          this.setImageResource(R.drawable.ic_kerynex_logo)
          this.setColorFilter(colors.primary)
        }, height = 96.dpi, gap = 40)
      root.put(label(caption(R.string.app_name), 26, bold = true)
        .center(), gap = 16)
      root.put(label(getString(R.string.about_version, BuildConfig.VERSION_NAME))
        .center(), gap = 10)
      root.put(label(caption(R.string.about_copyright), 14, colors.secondary)
        .center(), gap = 10)
      root.put(action(caption(R.string.about_notices)) {
        browser = true
        display()
      }, gap = 32)
      return@with
    }
    val search = root.put(field(R.string.notice_search))
    search.isVisible = null == selected
    val list = root.grow(items())
    search.isEnabled = false
    list.showLoading(true)
    reading = lifetime.launch {
      val (names, parts) = try {
        withContext(Dispatchers.IO) {
          val index = assets.open("third-party/index.tsv")
            .bufferedReader()
            .useLines { lines ->
              lines.groupBy({ it.substringBefore('\t') }, { it.substringAfter('\t') })
            }
          val sections = selected?.let { index[it] }
            .orEmpty()
            .flatMap { hash ->
              assets.open("third-party/$hash.txt")
                .bufferedReader()
                .useLines {
                  it.chunked(32)
                    .map { lines -> lines.joinToString("\n") }
                    .toList()
                }
            }
          index.keys to sections
        }
      } catch (x: Throwable) {
        ensureActive()
        list.emptyState(R.drawable.ic_ms_description, R.string.request_error, R.string.retry, action = this@AboutActivity::display)
        list.showLoading(false)
        return@launch
      }
      list.showLoading(false)
      list.emptyState(R.drawable.ic_ms_description, R.string.notice_empty)
      if (null == selected) {
        search.isEnabled = true
        search.doAfterTextChanged { text ->
          filter = text.toString()
          val entries = names.filter { it.contains(filter.trim(), true) }
          list.showRows(entries.map { name ->
            ListRow(name, name) {
              entry(name) {
                search.hideIme()
                selection = name
                display()
              }
            }
          })
        }
        search.setText(filter)
      } else {
        list.showRows(parts.mapIndexed { i, text -> ListRow(i.toString(), text) { label(text, 14)
          .apply { this.pad(14, 4) } } })
      }
    }
  }
}
