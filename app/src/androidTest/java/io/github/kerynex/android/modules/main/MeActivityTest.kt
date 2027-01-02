package io.github.kerynex.android.modules.main

import android.text.format.Formatter
import android.view.View
import android.widget.TextView
import io.github.kerynex.android.R
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.ProfileData
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.profile.ProfileUiState
import io.github.kerynex.android.modules.settings.languagePreview
import io.github.kerynex.android.modules.theme.colors
import io.github.kerynex.android.onMain
import io.github.kerynex.android.text
import io.github.kerynex.android.tree
import io.github.kerynex.android.widgets.ProgressButton
import org.junit.Assert.*
import org.junit.Test

class MeActivityTest {
  @Test
  fun previewKeepsOneDeviceEntryAndRetainsTheProfileAndRoutes() = onMain { context ->
    var route: String? = null
    var opened = false
    val page = MeActivity(context, ProgressButton(context), { route = it }, { opened = true }, {}, {}) {}
    val user = ProfileData(7, "User", "Kerynex User", "", "", null, null)
    val root = page.root
    val original = context.getString(R.string.tab_me)
    val name = checkNotNull(context.resources.configuration.locales[0]).language
    val tag = if ("zh" == name) "en" else "zh-CN"
    val target = context.languagePreview(tag)
    try {
      page.render(ProfileUiState(profile = user))
      root.measure(
        View.MeasureSpec.makeMeasureSpec(400.dpi, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(1600.dpi, View.MeasureSpec.EXACTLY)
      )
      root.layout(0, 0, root.measuredWidth, root.measuredHeight)
      val profile = checkNotNull(root.text(user.nickname))
      page.translate(target, tag, 2048L)
      assertEquals(original, context.getString(R.string.tab_me))
      assertSame(profile, root.text(user.nickname))
      assertNotNull(root.text(Formatter.formatShortFileSize(target, 2048L)))
      for (title in listOf(R.string.settings_security, R.string.settings_preferences, R.string.settings_other)) {
        val heading = checkNotNull(root.text(target.getString(title)))
        assertEquals(context.colors.primary, heading.currentTextColor)
      }
      val safety = checkNotNull(root.text(target.getString(R.string.safety_safety)))
      assertTrue((safety.parent as View).performClick())
      assertTrue(opened)
      val device = root.tree()
        .filterIsInstance<TextView>()
        .single { target.getString(R.string.devices_title) == it.text.toString() }
      assertTrue((device.parent as View).performClick())
      assertEquals(Routes.DEVICES, route)
    } finally {
      page.close()
    }
  }
}
