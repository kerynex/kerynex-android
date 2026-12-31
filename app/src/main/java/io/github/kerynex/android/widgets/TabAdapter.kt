package io.github.kerynex.android.widgets

import android.content.res.Resources
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.*
import androidx.recyclerview.widget.RecyclerView

internal class TabAdapter(private val tabs: List<Lazy<View>>) : RecyclerView.Adapter<TabAdapter.Holder>() {
  class Holder(val container: FrameLayout) : RecyclerView.ViewHolder(container)

  override fun getItemCount() = tabs.size

  // ViewPager can keep a page in its recycler after detaching it from the view tree.
  fun translateDetachedPages(resources: Resources) {
    for (page in tabs) {
      if (page.isInitialized() && !page.value.isAttachedToWindow) {
        page.value.refreshTranslations(resources)
      }
    }
  }

  override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(FrameLayout(parent.context)
    .apply {
      this.layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, MATCH_PARENT)
    })

  override fun onBindViewHolder(holder: Holder, position: Int) {
    val page = tabs[position].value
    (page.parent as? ViewGroup)?.removeView(page)
    holder.container.run {
      removeAllViews()
      addView(page, MATCH_PARENT, MATCH_PARENT)
    }
  }
}
