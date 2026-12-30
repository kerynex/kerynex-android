package io.github.kerynex.android.modules.profile

import io.github.kerynex.android.core.ContactData
import io.github.kerynex.android.core.ContactRelationship
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserProfileStateTest {
  @Test
  fun directIdIsSymmetricAndExcludesSelfAndInvalidUsers() {
    assertEquals(0x0000000C00000007L, profileConversationId(7, 12))
    assertEquals(profileConversationId(7, 12), profileConversationId(12, 7))
    assertNull(profileConversationId(12, 12))
    assertNull(profileConversationId(0, 12))
    assertNull(profileConversationId(7, -1))
  }

  @Test
  fun newConversationMuteAndUnmuteFollowTheCommittedState() {
    val contact = ContactRelationship(true, null, false, null)
    val original = UserProfileState()
      .withRelationship(contact)
    assertNull(original.muted)
    val muted = original.withRelationship(contact.copy(muted = true))
    assertEquals(true, muted.muted)
    assertEquals(false, muted.withRelationship(contact.copy(muted = false)).muted)
  }

  @Test
  fun blockingPreservesContactAndDeletionPreservesBlock() {
    val user = ContactData(7, "peer", "Peer", "", "Local")
    val member = ContactRelationship(true, user.alias, true, true)
    val blocked = UserProfileState(user = user)
      .withRelationship(member)
    assertTrue(blocked.isContact)
    assertEquals(true, blocked.blocked)
    assertEquals(user.alias, blocked.user?.alias)
    val deleted = blocked.withRelationship(member.copy(isContact = false, alias = null))
    assertFalse(deleted.isContact)
    assertEquals(true, deleted.blocked)
    assertNull(deleted.user?.alias)
    assertNull(deleted.muted)
  }
}
