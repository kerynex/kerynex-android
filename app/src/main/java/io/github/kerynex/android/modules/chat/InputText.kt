package io.github.kerynex.android.modules.chat

data class TextRange(val start: Int, val end: Int = start) {
  val collapsed get() = start == end
}

data class TextFieldValue(val text: String = "", val selection: TextRange = TextRange(0), val composition: TextRange? = null)

internal fun insertTextAtSelection(value: TextFieldValue, insertedText: String): TextFieldValue {
  val start = minOf(value.selection.start, value.selection.end)
  val end = maxOf(value.selection.start, value.selection.end)
  val updatedText = value.text.replaceRange(start, end, insertedText)
  val cursor = start + insertedText.length
  return value.copy(text = updatedText, selection = TextRange(cursor))
}
