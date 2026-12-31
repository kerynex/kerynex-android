package io.github.kerynex.android.widgets

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import androidx.core.widget.doAfterTextChanged
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.dpi

internal fun Context.contactEditor(
  present: (AlertDialog.Builder) -> AlertDialog,
  title: String,
  hint: Int,
  maximum: Int,
  initial: String = "",
  positive: Int,
  onSubmit: (String) -> Unit
) {
  val editor = field(hint)
    .apply {
      this.imeOptions = EditorInfo.IME_ACTION_DONE
      this.setText(initial)
      this.setSelection(this.length())
    }
  val content = column()
    .apply {
      this.setPadding(24.dpi, 12.dpi, 24.dpi, 0)
      this.put(editor)
    }
  val builder = AlertDialog.Builder(this)
    .setTitle(title)
    .setView(content)
    .setNegativeButton(R.string.cancel, null)
    .setPositiveButton(positive) { _, _ ->
      onSubmit(editor.text.toString()
        .trim())
    }
  if (initial.isNotEmpty()) {
    builder.setNeutralButton(R.string.search_clear) { _, _ -> onSubmit("") }
  }
  val dialog = present(builder)
  dialog.window?.setGravity(Gravity.TOP)
  val submit = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
  // Protobuf max_len counts Unicode code points, including supplementary characters.
  fun validate(value: CharSequence) {
    val valid = maximum >= Character.codePointCount(value, 0, value.length)
    editor.error = if (valid) null else getString(R.string.contact_text_limit, maximum)
    submit.isEnabled = valid
  }
  editor.doAfterTextChanged { validate(it ?: "") }
  validate(editor.text)
}
