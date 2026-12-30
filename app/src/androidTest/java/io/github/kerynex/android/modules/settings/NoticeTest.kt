package io.github.kerynex.android.modules.settings

import android.view.View
import android.widget.EditText
import android.widget.TextView
import io.github.kerynex.android.*
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.widgets.*
import org.junit.Assert.*
import org.junit.Test

class NoticeTest {
  @Test
  fun searchArchiveAndSupplementalNoticesOfflineAndReturn() = onHost {
    onActivity { it.navigate(Routes.ABOUT) }
    awaitView("notices action") { null != front.text(getString(R.string.about_notices)) }
    onActivity { it.front.text(it.getString(R.string.about_notices))!!
      .performClick() }
    awaitView("licenses") {
      front.tree()
        .filterIsInstance<androidx.recyclerview.widget.RecyclerView>()
        .any { 0 < (it.adapter?.itemCount ?: 0) }
    }
    fun input(host: LauncherActivity) = host.front.tree()
      .filterIsInstance<EditText>()
      .first()
    onActivity { input(it)
      .setText("missing.library.example") }
    awaitView("no results") {
      front.tree().filterIsInstance<androidx.recyclerview.widget.RecyclerView>()
        .any { it.adapter?.itemCount == 0 && it.contentDescription == getString(R.string.notice_empty) }
    }
    for ((query, label, body) in listOf(
      Triple("Material Symbols", "Material Symbols Rounded (Google)", "Apache License"),
      Triple("libyuv (CameraX)", "libyuv (CameraX)", "The LibYuv Project Authors"),
      Triple("glide:glide", "com.github.bumptech.glide:glide:", "Copyright 2014 Google"),
      Triple("protobuf-javalite", "com.google.protobuf:protobuf-javalite:", "Copyright 2008 Google Inc."),
      Triple("zxing", "com.google.zxing:core:", "Apache License")
    )) {
      fun row(host: LauncherActivity) = host.front.tree()
        .filterIsInstance<TextView>()
        .firstOrNull { it !is EditText && it.text.contains(label) }
      onActivity { input(it)
        .setText(query) }
      awaitView("notice $label") { null != row(this) }
      onActivity {
        val entry = row(it)!!.parent.parent as View
        entry.performClick()
      }
      awaitView("license $body") { front.tree()
        .filterIsInstance<TextView>()
        .any { it.text.contains(body) } }
      onActivity {
        it.button(R.string.back)
          .performClick()
        assertTrue(input(it).isShown)
      }
      awaitView("query restored") { query == input(this).text
        .toString() }
    }
    onActivity { it.button(R.string.back)
      .performClick() }
    awaitView("about") { null != front.text(getString(R.string.about_title)) }
  }

  @Test
  fun pushAvailabilityExplainsBothConfigurations() = onMain { context ->
    assertNotNull(context.pushNote(false)
      .text(context.getString(R.string.push_not_configured)))
    assertNotNull(context.pushNote(true)
      .text(context.getString(R.string.push_requires_service)))
  }
}
