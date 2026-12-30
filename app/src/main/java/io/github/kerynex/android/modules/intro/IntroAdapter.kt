package io.github.kerynex.android.modules.intro

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.Space
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal enum class IntroPage(val title: Int, val body: Int) {
  QUIET(R.string.intro_quiet, R.string.intro_quiet_body),
  RELIABLE(R.string.intro_reliable, R.string.intro_reliable_body),
  CONNECTED(R.string.intro_connected, R.string.intro_connected_body),
  AGENTS(R.string.intro_agents, R.string.intro_agents_body)
}

// The stationary artwork and the sliding text share the same split, including in landscape.
internal fun Context.introLayout(art: View, copy: View) = with(resources.configuration) {
  if (screenWidthDp > screenHeightDp && 600 > screenHeightDp) {
    row().apply {
      this.grow(art)
      this.grow(copy)
    }
  } else {
    column().apply {
      this.put(art, height = 0, weight = 3f)
      this.put(copy, height = 0, weight = 2f)
    }
  }
}

internal class IntroAdapter : RecyclerView.Adapter<IntroAdapter.Holder>() {
  class Holder(root: View, val title: TextView, val body: TextView) : RecyclerView.ViewHolder(root)

  override fun getItemCount() = IntroPage.entries.size

  override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = with(parent.context) {
    val title = label(size = 32, bold = true).center()
    ViewCompat.setAccessibilityHeading(title, true)
    val body = label(size = 16, color = colors.onSurfaceVariant).center()
    body.maxWidth = 360.dpi
    body.setLineSpacing(4.dpi.toFloat(), 1f)
    val copy = column()
      .apply {
        this.gravity = Gravity.CENTER_HORIZONTAL
        if (resources.configuration.screenWidthDp > resources.configuration.screenHeightDp) {
          this.gravity = Gravity.CENTER
        }
        this.pad(24, 12)
        this.put(title)
        this.put(body, width = ViewGroup.LayoutParams.WRAP_CONTENT, gap = 14)
      }
    val root = introLayout(Space(this), scroll(copy))
    root.layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, MATCH_PARENT)
    Holder(root, title, body)
  }

  override fun onBindViewHolder(holder: Holder, position: Int) {
    val page = IntroPage.entries[position]
    holder.title.bind(page.title)
    holder.body.bind(page.body)
  }

  private fun TextView.bind(resource: Int) {
    setTag(R.id.localized_text, context.caption(resource))
    setText(resource)
  }
}
