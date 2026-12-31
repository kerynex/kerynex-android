package io.github.kerynex.android.modules.profile

import android.view.View
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import io.github.kerynex.android.R
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.AccountType
import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.modules.main.contactProfileRow
import io.github.kerynex.android.onMain
import io.github.kerynex.android.text
import io.github.kerynex.android.widgets.RowsAdapter
import io.github.kerynex.android.widgets.items
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactProfileTest {
  @Test
  fun contactOpensProfileAndFindsTheCurrentAvatarOnReturn() = onMain { context ->
    val rows = RowsAdapter()
    val list = context.items()
      .apply { this.adapter = rows }
    val person = ContactData(42, "contact", "Contact", "", null)
    lateinit var profile: UserProfileActivity
    lateinit var tapped: View
    fun show(vararg people: ContactData) {
      // Clear first to force a synchronous rebind without a background diff or a network request.
      rows.submitList(null)
      rows.submitRows(people.map { user ->
        contactProfileRow(user, list, rows) { page, avatar ->
          profile = page
          tapped = avatar
        }
      })
      list.run {
        measure(View.MeasureSpec.makeMeasureSpec(360.dpi, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(480.dpi, View.MeasureSpec.EXACTLY))
        layout(0, 0, measuredWidth, measuredHeight)
      }
    }

    show(person)
    assertTrue(null != list.text(context.getString(R.string.contacts_no_signature)))
    assertNull(list.text(person.username))
    show(person.copy(signature = "  "))
    assertTrue(null != list.text(context.getString(R.string.contacts_no_signature)))
    show(person.copy(signature = "A short bio"))
    assertTrue(null != list.text("A short bio"))
    assertTrue(checkNotNull(rows.attachedRow(list, "42"))
      .performClick())
    assertEquals(Routes.userProfileRoute(42), profile.route)
    assertSame(tapped, profile.origin?.invoke())
    val other = person.copy(userId = 44)
    show(other, person.copy(alias = "Updated"))
    val updated = checkNotNull(profile.origin?.invoke())
    assertNotSame(tapped, updated)
    assertEquals(42, updated.tag)
    show(other)
    assertNull(profile.origin?.invoke())
  }

  @Test
  fun actionsFollowFriendshipAndBlockState() = onMain { context ->
    var conversation = 0L
    var removals = 0
    var aliases = 0
    val blockChanges = mutableListOf<Boolean>()
    val muteChanges = mutableListOf<Boolean>()
    val controls = UserProfileActions(context,
      message = { conversation = it },
      mute = { muteChanges.add(it) },
      block = { blockChanges.add(it) },
      remove = { ++removals },
      editAlias = { ++aliases })
    fun button(title: Int) = checkNotNull(controls.root.text(context.getString(title)))
    val send = controls.send
    assertNull(controls.root.text(context.getString(R.string.profile_message)))
    val editAlias = button(R.string.profile_edit_alias)
    val quiet = button(R.string.profile_mute) as SwitchCompat
    val block = button(R.string.profile_block)
    val delete = button(R.string.profile_delete_friend)
    controls.render(UserProfileState())
    assertFalse(editAlias.isVisible)
    assertFalse(send.isVisible || quiet.isVisible || block.isVisible || delete.isVisible)

    val person = ContactData(42, "alex", "Alex", "", null, accountType = AccountType.ACCOUNT_TYPE_USER)
    val peer = UserProfileState(user = person, conversationId = 42L, isContact = true, blocked = false, muted = false)
    controls.render(peer.copy(user = person.copy(accountType = AccountType.ACCOUNT_TYPE_AGENT)))
    assertTrue(editAlias.isVisible)
    controls.render(peer.copy(blocked = null, muted = null))
    assertFalse(send.isVisible || quiet.isVisible || block.isVisible)
    assertTrue(delete.isVisible)
    controls.render(peer)
    assertTrue(send.isVisible && quiet.isVisible && block.isVisible && delete.isVisible)
    assertTrue(editAlias.isVisible)
    editAlias.performClick()
    assertEquals(1, aliases)
    send.performClick()
    assertEquals(42L, conversation)
    quiet.performClick()
    controls.render(peer.copy(busy = true))
    assertFalse(editAlias.isEnabled)
    assertFalse(send.isEnabled || quiet.isEnabled || block.isEnabled || delete.isEnabled)
    assertTrue(quiet.isChecked)
    controls.render(peer.copy(actionFailed = true))
    assertFalse(quiet.isChecked)
    assertEquals(listOf(true), muteChanges)

    block.performClick()
    controls.render(peer.copy(blocked = true))
    assertFalse(send.isVisible)
    assertSame(block, button(R.string.blocked_users_unblock))
    block.performClick()
    assertEquals(listOf(true, false), blockChanges)
    delete.performClick()
    assertEquals(1, removals)
    controls.render(peer.copy(isContact = false))
    assertFalse(editAlias.isVisible)
    assertTrue(block.isVisible)
    assertFalse(send.isVisible || quiet.isVisible || delete.isVisible)
  }
}
