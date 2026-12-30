package io.github.kerynex.android.widgets

import io.github.kerynex.android.ktv.dpf
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.PopupWindow
import io.github.kerynex.android.R
import io.github.kerynex.android.modules.theme.colors
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

internal class BottomPopupWindow private constructor(builder: Builder) {
  companion object {
    const val CANCEL = 0
    const val CAMERA = 1
    const val GALLERY = 2
  }

  class Builder(val anchor: View) {
    fun build() = BottomPopupWindow(this)
  }

  private val anchor = builder.anchor

  suspend fun await(): Int = suspendCancellableCoroutine { response ->
    val context = anchor.context
    val root = FrameLayout(context)
    val popup = PopupWindow(root, -1, -1, true)
    var result = CANCEL
    val sheet = context.column()
      .apply {
        this.background = context.box(context.colors.surface, 24)
        pad(12, 12)
      }
    var closing = false
    fun close(choice: Int) {
      if (!closing) {
        closing = true
        result = choice
        sheet.animate()
          .translationY(sheet.height.toFloat())
          .setDuration(175)
          .withEndAction { popup.dismiss() }
          .start()
      }
    }
    root.setBackgroundColor(0x64000000)
    root.setOnClickListener { close(CANCEL) }
    root.addView(sheet, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    val list = context.items()
    sheet.put(list)
    val options = listOf(
      Triple(CAMERA, R.string.media_camera, Glyph.CAMERA),
      Triple(GALLERY, R.string.media_gallery, Glyph.GALLERY),
      Triple(CANCEL, R.string.cancel, Glyph.CLOSE)
    )
    list.showRows(options.map { (choice, title, glyph) ->
      ListRow(choice.toString(), choice) {
        val icon = android.widget.ImageView(context)
          .apply { setImageDrawable(context.symbol(glyph)) }
        context.entry(context.getString(title), icon = icon) { close(choice) }
      }
    })
    popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    popup.setOnDismissListener {
      sheet.animate()
        .cancel()
      if (response.isActive) {
        response.resume(result)
      }
    }
    popup.showAtLocation(anchor, Gravity.BOTTOM, 0, 0)
    sheet.translationY = 220.dpf
    sheet.animate()
      .translationY(0f)
      .setDuration(240)
      .start()
    response.invokeOnCancellation { anchor.post { popup.dismiss() } }
  }
}
