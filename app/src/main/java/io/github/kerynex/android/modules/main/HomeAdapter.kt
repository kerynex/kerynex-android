package io.github.kerynex.android.modules.main

import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import io.github.kerynex.android.base.*
import io.github.kerynex.android.widgets.*

internal class HomeAdapter(private val tabs: List<Lazy<View>>) : RecyclerView.Adapter<HomeAdapter.Holder>() {
  class Holder(val container: FrameLayout) : RecyclerView.ViewHolder(container)

  override fun getItemCount() = tabs.size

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
