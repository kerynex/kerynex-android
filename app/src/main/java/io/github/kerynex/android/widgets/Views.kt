package io.github.kerynex.android.widgets

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.view.setPadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.crossfade
import coil3.request.transformations
import coil3.transform.CircleCropTransformation
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*

internal fun Context.dp(value: Int) = (resources.displayMetrics.density * value + 0.5f).toInt()

internal fun View.pad(horizontal: Int, vertical: Int) {
  setPadding(context.dp(horizontal), context.dp(vertical), context.dp(horizontal), context.dp(vertical))
}

internal fun Context.box(fill: Int, radius: Int = 12, stroke: Int? = null) = GradientDrawable().apply {
  this.cornerRadius = dp(radius).toFloat()
  setColor(fill)
  if (null != stroke) {
    setStroke(dp(1), stroke)
  }
}

internal fun View.press(fill: Int = Color.TRANSPARENT, radius: Int = 12, action: () -> Unit) {
  val ink = ColorStateList.valueOf(context.colors.primary and 0x00ffffff or 0x24000000)
  background = RippleDrawable(ink, context.box(fill, radius), context.box(Color.WHITE, radius))
  setOnClickListener { action() }
  isFocusable = true
}

internal fun Context.column() = LinearLayout(this).apply {
  this.orientation = LinearLayout.VERTICAL
}

internal fun Context.row() = LinearLayout(this).apply {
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
    params.topMargin = context.dp(gap)
  } else {
    params.marginStart = context.dp(gap)
  }
  addView(item, params)
  return item
}

internal fun <T : View> LinearLayout.grow(item: T): T =
  if (LinearLayout.VERTICAL == orientation) put(item, MATCH_PARENT, 0, 1f) else put(item, 0, WRAP_CONTENT, 1f)

internal fun Context.scroll(body: View) = ScrollView(this).apply {
  this.isFillViewport = true
  this.isVerticalScrollBarEnabled = false
  addView(body, MATCH_PARENT, WRAP_CONTENT)
}

internal fun Context.label(value: CharSequence = "", size: Int = 15, color: Int = colors.onSurface, bold: Boolean = false) =
  TextView(this).apply {
    this.text = value
    this.textSize = size.toFloat()
    this.includeFontPadding = false
    setTextColor(color)
    if (bold) {
      this.typeface = Typeface.DEFAULT_BOLD
    }
  }

internal fun TextView.single(): TextView = apply {
  this.maxLines = 1
  this.ellipsize = TextUtils.TruncateAt.END
}

internal fun TextView.center(): TextView = apply { this.gravity = Gravity.CENTER }

internal fun Context.action(text: CharSequence, primary: Boolean = false, click: () -> Unit): TextView {
  val ink = if (primary) colors.onPrimary else colors.primary
  return label(text, 15, ink, true).center().apply {
    this.minHeight = dp(46)
    this.setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(ink and 0xffffff or 0x80000000.toInt(), ink)))
    press(if (primary) colors.primary else Color.TRANSPARENT, 22, click)
    pad(14, 10)
  }
}

internal fun Context.field(hintId: Int, kind: Int = InputType.TYPE_CLASS_TEXT): EditText = EditText(this).apply {
  this.background = box(colors.surfaceVariant, 16, colors.outline)
  this.isSingleLine = true
  this.inputType = kind
  this.textSize = 16f
  this.minHeight = dp(54)
  this.imeOptions = EditorInfo.IME_ACTION_NEXT
  this.setHint(hintId)
  setHintTextColor(colors.onSurfaceVariant)
  setTextColor(colors.onSurface)
  pad(16, 12)
  this.onFocusChangeListener = View.OnFocusChangeListener { v, hasFocus ->
    v.background = box(colors.surfaceVariant, 16, if (hasFocus) colors.primary else colors.outline)
  }
}

internal fun View.hideIme() {
  context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
  clearFocus()
}

internal fun Context.notice(text: CharSequence?) {
  if (!text.isNullOrBlank()) {
    Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
  }
}

internal fun Context.avatar(title: String, url: String?, size: Int = 46): View {
  val face = FrameLayout(this)
  val letter = title.trim().takeIf { it.isNotEmpty() }?.let { it.substring(0, it.offsetByCodePoints(0, 1)).uppercase() }.orEmpty()
  face.addView(label(letter, size * 2 / 5, colors.primary, true).center().apply {
    this.background = box(colors.primaryContainer, size)
  }, dp(size), dp(size))
  if (!url.isNullOrBlank()) {
    val photo = ImageView(this)
    face.addView(photo, dp(size), dp(size))
    photo.load(url) {
      crossfade(true)
      transformations(CircleCropTransformation())
    }
  }
  return face
}

internal fun Context.entry(
  title: CharSequence,
  detail: CharSequence = "",
  icon: View? = null,
  suffix: View? = null,
  click: (() -> Unit)? = null
): LinearLayout = row().apply {
  this.minimumHeight = dp(60)
  if (null != click) {
    press(action = click)
  }
  pad(16, 10)
  if (null != icon) {
    put(icon)
  }
  val center = grow(column())
  if (null != icon) {
    center.setPadding(dp(12), 0, dp(8), 0)
  }
  center.put(label(title, 16, colors.onSurface, true).single())
  if (detail.isNotBlank()) {
    center.put(label(detail, 14, colors.onSurfaceVariant).single(), gap = 4)
  }
  if (null != suffix) {
    put(suffix)
  }
}

internal fun Context.top(title: CharSequence, back: (() -> Unit)? = null, vararg actions: View) = row().apply {
  this.minimumHeight = dp(58)
  setBackgroundColor(colors.surface)
  pad(8, 4)
  if (null != back) {
    put(iconButton(Glyph.BACK, R.string.back, back))
  }
  grow(label(title, if (null == back) 24 else 19, colors.onSurface, true).single().apply { pad(8, 4) })
  actions.forEach { put(it) }
}

internal fun Context.items() = RecyclerView(this).apply {
  this.layoutManager = LinearLayoutManager(this@items)
  this.clipToPadding = false
  this.itemAnimator = null
}

internal fun RecyclerView.showRows(rows: List<ListRow>) {
  val current = adapter as? RowsAdapter ?: RowsAdapter().also { adapter = it }
  current.submitList(rows)
}

internal fun Context.section(text: CharSequence) = label(text, 14, colors.primary, true).apply { pad(16, 12) }
