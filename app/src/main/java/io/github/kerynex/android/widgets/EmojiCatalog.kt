package io.github.kerynex.android.widgets

import java.io.BufferedReader

internal data class EmojiImage(val offset: Int, val size: Int)
internal data class EmojiCategory(val icon: String, val emojis: List<String>)

internal class EmojiCatalog(reader: BufferedReader) {
  private val images = HashMap<String, EmojiImage>(5120)
  val categories: List<EmojiCategory>

  init {
    val groups = linkedMapOf<String, MutableList<String>>()
    reader.forEachLine { line ->
      val (glyph, offset, size, category) = line.split('\t')
      images[normalize(glyph)] = EmojiImage(offset.toInt(), size.toInt())
      if ("-" != category) {
        groups.getOrPut(category) { mutableListOf() }
          .add(glyph)
      }
    }
    categories = groups.map { (icon, values) -> EmojiCategory(icon, values) }
  }

  // Match entire sequences even on devices whose system emoji tables predate the pack.
  // An unsupported compound must never display a supported prefix followed by broken pieces.
  fun visit(text: String, emit: (Int, Int, EmojiImage) -> Unit) {
    var cursor = 0
    while (cursor < text.length) {
      val start = cursor
      val first = Character.codePointAt(text, cursor)
      cursor += Character.charCount(first)
      if (!candidate(first)) {
        continue
      }
      if (first in FLAGS && cursor < text.length && Character.codePointAt(text, cursor) in FLAGS) {
        cursor += 2
      }
      while (cursor < text.length) {
        val next = Character.codePointAt(text, cursor)
        if (JOINER == next) {
          ++cursor
          if (cursor < text.length) {
            cursor += Character.charCount(Character.codePointAt(text, cursor))
          }
        } else if (next in SELECTORS || next in TONES || next in TAGS || KEYCAP == next) {
          cursor += Character.charCount(next)
        } else {
          break
        }
      }
      if (1 == cursor - start && (0x00ae >= first || 0x2122 == first)) {
        continue
      }
      val glyph = text.substring(start, cursor)
      val image = images[normalize(glyph)] ?: continue
      emit(start, cursor, image)
    }
  }

  companion object {
    private const val JOINER = 0x200d
    private const val KEYCAP = 0x20e3
    private val SELECTORS = 0xfe0e..0xfe0f
    private val FLAGS = 0x1f1e6..0x1f1ff
    private val TONES = 0x1f3fb..0x1f3ff
    private val TAGS = 0xe0020..0xe007f

    private fun normalize(value: String) = value.replace("\ufe0f", "")

    private fun symbol(code: Int) = code in 0x203c..0x2b55 || 0x00a9 == code || 0x00ae == code ||
      0x3030 == code || 0x303d == code || 0x3297 == code || 0x3299 == code

    private fun candidate(code: Int) = code in 0x1f000..0x1faff || symbol(code) ||
      0x23 == code || 0x2a == code || code in 0x30..0x39

    fun hasCandidate(text: CharSequence): Boolean {
      for (char in text) {
        if (char in '\ud83c'..'\ud83e' || symbol(char.code)) {
          return true
        }
      }
      return false
    }
  }
}
