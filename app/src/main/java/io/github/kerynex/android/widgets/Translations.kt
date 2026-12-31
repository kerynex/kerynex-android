package io.github.kerynex.android.widgets

import android.content.Context
import android.content.res.Resources
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import androidx.viewpager2.widget.ViewPager2
import io.github.kerynex.android.R

internal class Caption(val key: Int, private val value: String) : CharSequence by value {
  override fun toString() = value
}

internal fun Context.caption(key: Int) = Caption(key, getString(key))

internal fun View.refreshTranslations(resources: Resources = context.resources) {
  if (this is TextView) {
    (getTag(R.id.localized_text) as? Caption)?.let {
      if (text.toString() == it.toString()) {
        val translated = Caption(it.key, resources.getString(it.key))
        text = translated.toString()
        setTag(R.id.localized_text, translated)
      }
    }
    (getTag(R.id.localized_hint) as? Int)
      ?.let { hint = resources.getString(it) }
  }
  (getTag(R.id.localized_description) as? Int)
    ?.let { contentDescription = resources.getString(it) }
  if (this is ViewGroup) {
    children.forEach { it.refreshTranslations(resources) }
  }
  if (this is ViewPager2) {
    (adapter as? TabAdapter)
      ?.translateDetachedPages(resources)
  }
  if (this is RecyclerListView) {
    translateEmptyState()
    if (adapter is RowSlots) {
      val current = adapter
      post {
        if (isAttachedToWindow && adapter === current) {
          current?.notifyItemRangeChanged(0, current.itemCount)
        }
      }
    }
  }
}
