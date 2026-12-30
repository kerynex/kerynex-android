package io.github.kerynex.android.modules.main

import android.view.View
import io.github.kerynex.android.R
import io.github.kerynex.android.core.ProfileData
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.onMain
import io.github.kerynex.android.text
import io.github.kerynex.android.tree
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class ProfileHeaderTest {
  @Test
  fun avatarIsTheOnlyEditTargetAndTextSharesItsEdges() = onMain { context ->
    var clicked: View? = null
    val header = ProfileHeader(context) { clicked = it }
    val user = ProfileData(7, "user_4f644a5b", "Roy", "", "helloworld", null, null)
    header.render(user)
    val root = header.root
    val face = root.tree().single { it.contentDescription == context.getString(R.string.edit_profile_title) }
    val nickname = checkNotNull(root.text(user.nickname))
    val signature = checkNotNull(root.text(user.signature))
    val handle = checkNotNull(root.text("@user_4f644a5b"))
    for (width in listOf(320.dpi, 412.dpi)) {
      root.run {
        measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        layout(0, 0, measuredWidth, measuredHeight)
      }
      val labels = nickname.parent as View
      assertEquals(face.top, labels.top + nickname.top)
      assertEquals(face.bottom, labels.top + handle.bottom)
      assertTrue(1 >= abs(signature.top - nickname.bottom - (handle.top - signature.bottom)))
      assertTrue(nickname.bottom <= signature.top && signature.bottom <= handle.top)
    }
    assertFalse(root.isClickable)
    assertTrue(face.performClick())
    assertSame(face, clicked)
    header.render(user.copy(username = "@user_4f644a5b"))
    assertEquals("@user_4f644a5b", handle.text.toString())
  }
}
