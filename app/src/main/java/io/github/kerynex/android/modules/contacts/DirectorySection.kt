package io.github.kerynex.android.modules.contacts

import android.content.Context
import android.view.View
import android.widget.ImageView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.widgets.*

internal class DirectorySection(
  context: Context,
  val title: Int,
  val icon: Glyph,
  initiallyExpanded: Boolean,
  private val changed: (DirectorySection) -> Unit
) {
  var expanded = initiallyExpanded
    private set
  private val chevron = FolderChevronDrawable(context.colors.onSurfaceVariant, expanded)
  private val count = context.label("0", 14, context.colors.onSurfaceVariant)
    .apply {
      typeface = android.graphics.Typeface.MONOSPACE
      gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
      setSingleLine()
      minWidth = kotlin.math.ceil(paint.measureText("99999")).toInt()
    }

  fun count(value: Int) {
    val label = value.toString()
    if (count.text.toString() != label) count.text = label
  }

  val root = context.row()
    .apply {
      this.minimumHeight = 56.dpi
      this.pad(16, 8)
      this.press(context.colors.surface, 0) { toggle() }
      this.put(count)
      this.put(ImageView(context)
        .apply { this.setImageDrawable(context.symbol(icon, context.colors.primary)) }, 24.dpi, 24.dpi, gap = 8)
      this.grow(context.label(context.caption(title), 16, context.colors.primary, true)
        .single()
        .apply { this.setPaddingRelative(12.dpi, 0, 12.dpi, 0) })
      this.put(ImageView(context)
        .apply { this.setImageDrawable(chevron) }, 24.dpi, 24.dpi)
      ViewCompat.setAccessibilityHeading(this, true)
      this.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = translate()
        override fun onViewDetachedFromWindow(v: View) = chevron.finish()
      })
    }

  init {
    translate()
  }

  fun toggle() {
    expanded = !expanded
    chevron.setExpanded(expanded, animate = true)
    translate()
    changed(this)
  }

  fun translate() {
    val state = if (expanded) R.string.contacts_expanded else R.string.contacts_collapsed
    ViewCompat.setStateDescription(root, root.context.getString(state))
    val collapse = AccessibilityActionCompat.ACTION_COLLAPSE
    val expand = AccessibilityActionCompat.ACTION_EXPAND
    ViewCompat.removeAccessibilityAction(root, if (expanded) expand.id else collapse.id)
    ViewCompat.replaceAccessibilityAction(root, if (expanded) collapse else expand, null) { _, _ ->
      root.performClick()
    }
  }
}
