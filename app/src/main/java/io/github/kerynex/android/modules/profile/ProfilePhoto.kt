package io.github.kerynex.android.modules.profile

import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import io.github.kerynex.android.R
import io.github.kerynex.android.base.BaseActivity
import io.github.kerynex.android.modules.chat.MediaViewer
import io.github.kerynex.android.widgets.avatar
import io.github.kerynex.android.widgets.hideIme

internal fun FrameLayout.bindProfilePhoto(name: String, url: String?, size: Int, present: (BaseActivity) -> Unit) {
  removeAllViews()
  addView(context.avatar(name, url, size), MATCH_PARENT, MATCH_PARENT)
  tag = url
  if (url.isNullOrBlank()) {
    setOnClickListener(null)
    isClickable = false
    isFocusable = false
    contentDescription = null
    setTag(R.id.localized_description, null)
    return
  }
  contentDescription = context.getString(R.string.avatar_view)
  setTag(R.id.localized_description, R.string.avatar_view)
  isFocusable = true
  setOnClickListener { source ->
    rootView.findFocus()?.hideIme()
    MediaViewer(present).show(source, false) { url }
  }
}
