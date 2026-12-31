package io.github.kerynex.android.widgets

import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.ktv.dpf
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.MarginLayoutParams
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.setPadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*


internal fun View.pad(horizontal: Int, vertical: Int) {
  setPadding(horizontal.dpi, vertical.dpi, horizontal.dpi, vertical.dpi)
}

internal fun Context.box(fill: Int, radius: Int = 12, stroke: Int? = null) = GradientDrawable()
  .apply {
    this.cornerRadius = radius.dpf
    this.setColor(fill)
    if (null != stroke) {
      this.setStroke(1.dpi, stroke)
    }
  }

internal fun View.press(fill: Int = context.colors.transparent, radius: Int = 12, action: () -> Unit) {
  val palette = context.colors
  val ink = ColorStateList.valueOf(palette.ripple)
  background = RippleDrawable(ink, context.box(fill, radius), context.box(palette.white, radius))
  setOnClickListener { action() }
  isFocusable = true
}

internal fun Context.column() = LinearLayout(this)
  .apply {
    this.orientation = LinearLayout.VERTICAL
  }

internal fun Context.row() = LinearLayout(this)
  .apply {
    this.orientation = LinearLayout.HORIZONTAL
    this.gravity = Gravity.CENTER_VERTICAL
  }

internal fun <T : View> LinearLayout.put(
  item: T,
  width: Int = if (LinearLayout.VERTICAL == orientation) MATCH_PARENT else WRAP_CONTENT,
  height: Int = WRAP_CONTENT,
  weight: Float = 0f,
  gap: Int = 0
): T {
  val params = LinearLayout.LayoutParams(width, height, weight)
  if (LinearLayout.VERTICAL == orientation) {
    params.topMargin = gap.dpi
  } else {
    params.marginStart = gap.dpi
  }
  addView(item, params)
  return item
}

internal fun <T : View> LinearLayout.grow(item: T): T =
  if (LinearLayout.VERTICAL == orientation) put(item, MATCH_PARENT, 0, 1f) else put(item, 0, WRAP_CONTENT, 1f)

internal fun Context.scroll(body: View) = ScrollView(this)
  .apply {
    this.isFillViewport = true
    this.isVerticalScrollBarEnabled = false
    this.addView(body, MATCH_PARENT, WRAP_CONTENT)
  }

// Keep the viewport fixed. Only extend the manual scroll range for controls behind the keyboard.
internal fun Context.scrollForm(body: View) = scroll(body)
  .also { scroll ->
    val bottom = body.paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
      val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
      val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
      val extra = (ime.bottom - safe.bottom).coerceAtLeast(0)
      body.setPadding(body.paddingLeft, body.paddingTop, body.paddingRight, bottom + extra)
      insets
    }
  }

internal fun Context.label(
  value: CharSequence = "",
  size: Int = 16,
  color: Int = colors.onSurface,
  bold: Boolean = false,
  renderEmoji: Boolean = false
) = TextView(this)
  .apply {
    if (value is Caption) {
      this.setTag(R.id.localized_text, value)
    }
    this.textSize = size.toFloat()
    this.includeFontPadding = false
    this.setTextColor(color)
    if (bold) {
      this.typeface = Typeface.DEFAULT_BOLD
    }
    if (renderEmoji) {
      this.emoji(value)
    } else {
      this.text = value
    }
  }

internal fun TextView.single(): TextView = apply {
  this.maxLines = 1
  this.ellipsize = TextUtils.TruncateAt.END
}

internal fun TextView.center(): TextView = apply { this.gravity = Gravity.CENTER }

internal fun Context.action(text: CharSequence, primary: Boolean = false, click: () -> Unit): TextView {
  val palette = colors
  val ink = if (primary) {
    palette.onPrimary
  } else {
    palette.primary
  }
  val disabled = if (primary) {
    palette.onPrimaryDisabled
  } else {
    palette.primaryDisabled
  }
  val fill = if (primary) {
    palette.primary
  } else {
    palette.transparent
  }
  return label(text, 16, ink, true)
    .center()
    .apply {
      this.minHeight = 46.dpi
      this.setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(disabled, ink)))
      this.press(fill, 22, click)
      this.pad(14, 10)
    }
}

internal fun Context.field(hintId: Int, kind: Int = InputType.TYPE_CLASS_TEXT, floating: Boolean = false): EditText {
  val editor = if (floating) {
    FloatingField(this)
      .apply { this.setPadding(16.dpi, 18.dpi, 16.dpi, 10.dpi) }
  } else {
    val palette = colors
    AppCompatEditText(this)
      .apply {
        this.background = StateListDrawable()
          .apply {
            this.addState(intArrayOf(android.R.attr.state_focused), box(palette.transparent)
              .apply { this.setStroke(2.dpi, palette.primary) })
            this.addState(intArrayOf(), box(palette.transparent, stroke = palette.outline))
          }
        this.setTextColor(palette.onSurface)
        this.setHintTextColor(palette.onSurfaceVariant)
        this.pad(16, 12)
      }
  }
  return editor.apply {
    this.gravity = Gravity.START or Gravity.CENTER_VERTICAL
    this.isSingleLine = true
    this.inputType = kind
    this.textSize = 16f
    this.minHeight = if (floating) 62.dpi else 52.dpi
    this.imeOptions = EditorInfo.IME_ACTION_NEXT
    this.setHint(hintId)
    this.setTag(R.id.localized_hint, hintId)
  }
}

internal fun View.hideIme() {
  context.getSystemService(InputMethodManager::class.java)
    .hideSoftInputFromWindow(windowToken, 0)
  clearFocus()
}

internal fun Context.notice(text: CharSequence?) {
  if (!text.isNullOrBlank()) {
    Toast.makeText(this, text, Toast.LENGTH_SHORT)
      .show()
  }
}

internal fun Context.avatar(title: String, url: String?, size: Int = 46): View {
  val face = FrameLayout(this)
  val letter = title.trim()
    .takeIf { it.isNotEmpty() }
    ?.let { it.substring(0, it.offsetByCodePoints(0, 1))
      .uppercase() }
    .orEmpty()
  // Round the initial to the nearest pair of sp before Android applies the user's font scale.
  val initialSize = ((size + 2) / 5) * 2
  face.addView(label(letter, initialSize, colors.primary, true)
    .center()
    .apply {
      this.background = box(colors.primaryContainer, size)
    }, size.dpi, size.dpi)
  if (!url.isNullOrBlank()) {
    val photo = ImageView(this)
    face.addView(photo, size.dpi, size.dpi)
    photo.loadCached(url, circle = true)
  }
  return face
}

internal fun Context.entry(
  title: CharSequence,
  detail: CharSequence = "",
  icon: View? = null,
  suffix: View? = null,
  renderEmoji: Boolean = false,
  click: (() -> Unit)? = null
): LinearLayout = row()
  .apply {
    this.minimumHeight = 60.dpi
    if (null != click) {
      this.press(action = click)
    }
    this.pad(16, 10)
    if (null != icon) {
      this.put(icon)
    }
    val center = this.grow(column())
    if (null != icon) {
      center.setPadding(12.dpi, 0, 8.dpi, 0)
    }
    center.put(label(title, 16, colors.onSurface, true, renderEmoji = renderEmoji)
      .single())
    if (detail.isNotBlank()) {
      center.put(label(detail, 14, colors.onSurfaceVariant, renderEmoji = renderEmoji)
        .single(), gap = 4)
    }
    if (null != suffix) {
      this.put(suffix)
    }
  }

internal const val TOP_BAR_HEIGHT = 58
internal const val ACTION_BAR_ELEVATION = 4

internal fun <T : View> T.actionBarSurface(): T = apply {
  if (null == this.background) {
    this.setBackgroundColor(context.colors.elevatedSurface)
  }
  this.elevation = ACTION_BAR_ELEVATION.dpf
}

internal fun Context.navigationRow(elevated: Boolean = true) = row()
  .apply {
    this.minimumHeight = TOP_BAR_HEIGHT.dpi
    this.setPaddingRelative(0, 0, 8.dpi, 0)
    if (elevated) {
      this.actionBarSurface()
    }
  }

internal fun Context.backButton(params: MarginLayoutParams, description: Int = R.string.back, action: () -> Unit): ImageButton =
  iconButton(Glyph.BACK, description, action)
    .apply {
      this.scaleType = ImageView.ScaleType.CENTER
      this.pad(0, 0)
      // Align the drawable while preserving the full touch target.
      params.marginStart = 16.dpi - (params.width - this.drawable.intrinsicWidth) / 2
      this.layoutParams = params
    }

internal fun LinearLayout.putBack(description: Int = R.string.back, action: () -> Unit): ImageButton {
  val touch = 48.dpi
  val params = LinearLayout.LayoutParams(touch, touch)
    .apply {
      this.gravity = Gravity.TOP
      this.topMargin = (TOP_BAR_HEIGHT.dpi - touch) / 2
    }
  val arrow = context.backButton(params, description, action)
  addView(arrow)
  return arrow
}

internal fun Context.top(title: CharSequence, back: (() -> Unit)? = null, vararg actions: View) = navigationRow()
  .apply {
    if (null == back) {
      this.pad(8, 4)
    } else {
      this.putBack(action = back)
    }
    this.grow(label(title, if (null == back) 24 else 20, colors.onSurface, true)
      .single()
      .apply { this.pad(8, 4) })
    actions.forEach { this.put(it) }
  }

internal fun Context.items() = RecyclerListView(this)
  .apply {
    this.layoutManager = LinearLayoutManager(this@items)
    this.clipToPadding = false
    this.itemAnimator = null
  }

// Small, fixed forms keep their live controls when a row is recycled or the language changes.
internal fun RecyclerListView.showControls(controls: List<View>) {
  showRows(controls.mapIndexed { index, control ->
    ListRow(index.toString(), control) {
      (control.parent as? android.view.ViewGroup)
        ?.removeView(control)
      control
    }
  })
}

internal fun RecyclerView.showRows(rows: List<ListRow>) {
  val current = adapter as? RowsAdapter ?: RowsAdapter()
    .also { adapter = it }
  current.submitList(rows)
}

internal fun Context.section(text: CharSequence) = label(text, 14, colors.primary, true)
  .apply { this.pad(16, 12) }
