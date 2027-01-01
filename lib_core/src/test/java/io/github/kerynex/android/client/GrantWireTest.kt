package io.github.kerynex.android.client

import com.api.v1.GrantAgentAccessResponse
import com.shared.v1.ErrorDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GrantWireTest {
  private fun wire(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

  @Test fun decodeGrantAndDenialsFromProtocolContract() {
    val grant = GrantAgentAccessResponse.parseFrom(
      wire("0a22084d102a181b20818080808080801028ffffffffffffffff7f30013880f0cc86a637")
    ).grant
    assertEquals(77L, grant.grantId)
    assertEquals(42, grant.ownerId)
    assertEquals(27, grant.agentId)
    assertEquals(9007199254740993L, grant.conversationId)
    assertEquals(Long.MAX_VALUE, grant.messageId)
    assertTrue(grant.includeAttachment)
    assertEquals(1900000000000L, grant.expiresAt)
    val denied = ErrorDetail.parseFrom(wire("088f4712124147454e545f4752414e545f44454e494544"))
    assertEquals(9103, denied.errorCode)
    assertEquals("AGENT_GRANT_DENIED", denied.errorName)
    val consent = ErrorDetail.parseFrom(wire("089047121b4154544143484d454e545f434f4e53454e545f5245515549524544"))
    assertEquals(9104, consent.errorCode)
    assertEquals("ATTACHMENT_CONSENT_REQUIRED", consent.errorName)
  }
}
