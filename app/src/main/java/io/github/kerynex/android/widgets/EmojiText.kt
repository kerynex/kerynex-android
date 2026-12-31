package io.github.kerynex.android.widgets

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.NoCopySpan
import android.text.Spannable
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.text.style.UpdateAppearance
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.graphics.withScale
import androidx.core.widget.doAfterTextChanged
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

internal fun TextView.emoji(value: CharSequence, iconSize: Int = 0) {
  if (!EmojiCatalog.hasCandidate(value) && value !is Spanned) {
    text = value
    return
  }
  setText(value, TextView.BufferType.SPANNABLE)
  val content = text as? Spannable ?: return
  decorate(content, iconSize)
}

internal fun AppCompatEditText.attachEmoji() {
  isEmojiCompatEnabled = false
  text?.let { decorate(it, 0) }
  doAfterTextChanged { content ->
    if (null != content) {
      decorate(content, 0)
    }
  }
}

private fun TextView.decorate(content: Spannable, iconSize: Int) {
  val catalog = EmojiImages.catalog
  if (null == catalog) {
    if (!EmojiCatalog.hasCandidate(content)) {
      return
    }
    val view = WeakReference(this)
    val buffer = WeakReference(content)
    EmojiImages.load(context)
      .invokeOnCompletion { failure ->
        val owner = view.get()
        val target = buffer.get()
        if (null == failure && null != owner && null != target && owner.text === target) {
          owner.decorate(target, iconSize)
        }
      }
    return
  }
  val previous = content.getSpans(0, content.length, EmojiSpan::class.java)
    .associateByTo(mutableMapOf()) { content.getSpanStart(it) }
  val source = content.toString()
  catalog.visit(source) { start, end, image ->
    val old = previous.remove(start)
    if (null != old && old.matches(this, image, iconSize) && end == content.getSpanEnd(old)) {
      return@visit
    }
    if (null != old) {
      content.removeSpan(old)
    }
    // Preserve Markdown images, tables and any replacement spans owned by the input method.
    if (content.getSpans(start, end, ReplacementSpan::class.java)
        .any { it !is EmojiSpan }) {
      return@visit
    }
    content.setSpan(EmojiSpan(this, image, iconSize), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
  }
  previous.values.forEach { content.removeSpan(it) }
}

// A plain invalidate can reuse the editor's cached text display list after async decoding.
private object RepaintEmoji : UpdateAppearance, NoCopySpan

internal fun TextView.redrawEmoji() {
  val content = text as? Spannable ?: return
  if (content.isNotEmpty()) {
    content.setSpan(RepaintEmoji, 0, content.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    content.removeSpan(RepaintEmoji)
  }
}

private class EmojiSpan(
  view: TextView,
  private val image: EmojiImage,
  private val iconSize: Int
) : ReplacementSpan(), NoCopySpan {
  private val host = WeakReference(view)
  private val rect = RectF()
  private var lastImage: WeakReference<Bitmap>? = null

  fun matches(view: TextView, value: EmojiImage, size: Int) =
    host.get() === view && image == value && iconSize == size

  private fun edge(paint: Paint) = if (0 < iconSize) {
    iconSize
  } else {
    (paint.descent() - paint.ascent()).roundToInt()
  }

  override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
    if (null != fm) {
      paint.getFontMetricsInt(fm)
      if (0 < iconSize) {
        fm.ascent = (fm.ascent + fm.descent - iconSize) / 2
        fm.descent = fm.ascent + iconSize
        fm.top = fm.ascent
        fm.bottom = fm.descent
      }
    }
    return edge(paint)
  }

  override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
    val owner = host.get() ?: return
    val size = edge(paint)
      .toFloat()
    val bitmap = lastImage?.get() ?: EmojiImages.bitmap(owner, image)
      ?.also { lastImage = WeakReference(it) }
    if (null == bitmap) {
      // Hold the same line width while the first PNG is decoded, including on older keyboards.
      if (0 == iconSize || EmojiImages.unavailable(image)) {
        val width = paint.measureText(text, start, end)
        val scale = minOf(1f, size / width.coerceAtLeast(1f))
        val center = x + size / 2f
        canvas.withScale(scale, scale, center, y.toFloat()) {
          drawText(text, start, end, center - width / 2f, y.toFloat(), paint)
        }
      }
      return
    }
    val vertical = y + (paint.ascent() + paint.descent() - size) / 2f
    rect.set(x, vertical, x + size, vertical + size)
    canvas.drawBitmap(bitmap, null, rect, ink)
  }

  companion object {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
  }
}
