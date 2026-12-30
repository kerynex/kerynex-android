package io.github.kerynex.android.widgets

import android.content.Context
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import io.github.kerynex.android.R

internal class Caption(val key: Int, private val value: String) : CharSequence by value {
  override fun toString() = value
}

internal fun Context.caption(key: Int) = Caption(key, getString(key))

internal fun View.refreshTranslations() {
  if (this is TextView) {
    (getTag(R.id.localized_text) as? Caption)?.let {
      if (text.toString() == it.toString()) {
        val translated = context.caption(it.key)
        text = translated.toString()
        setTag(R.id.localized_text, translated)
      }
    }
    (getTag(R.id.localized_hint) as? Int)?.let { setHint(it) }
  }
  (getTag(R.id.localized_description) as? Int)?.let { contentDescription = context.getString(it) }
  if (this is ViewGroup) {
    children.forEach { it.refreshTranslations() }
  }
  if (this is RecyclerListView) {
    translateEmptyState()
    if (adapter is RowsAdapter) {
      post { adapter?.notifyItemRangeChanged(0, adapter?.itemCount ?: 0) }
    }
  }
}
