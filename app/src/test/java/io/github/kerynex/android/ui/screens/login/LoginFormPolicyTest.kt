package io.github.kerynex.android.ui.screens.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginFormPolicyTest {
    @Test
    fun resetPasswordUsesCharacterMinimumAndUtf8ByteLimit() {
        assertTrue(validResetPassword("Aa1" + "界".repeat(23)))
        for (invalid in listOf("Short1", "lowercase1", "UPPERCASE1", "NoDigits", "Aa1" + "界".repeat(24))) {
            assertFalse(validResetPassword(invalid))
        }
    }

    @Test
    fun phoneIdentityRequiresSixToTwentyDigits() {
        assertTrue(isValidPhoneIdentity("2025550101"))
        assertFalse(isValidPhoneIdentity("12345"))
        assertFalse(isValidPhoneIdentity("202-555-0101"))
    }

    @Test
    fun emailIdentityRequiresOneAtAndDomainSuffix() {
        assertTrue(isValidEmailIdentity("sampleuser@example.com"))
        assertFalse(isValidEmailIdentity("sampleuser@example"))
        assertFalse(isValidEmailIdentity("sampleuser @example.com"))
    }

    @Test
    fun destinationMaskKeepsEnoughContextForVerification() {
        assertEquals("sa***@example.com", maskLoginDestination("sampleuser@example.com", true))
        assertEquals("+12 •••• 0101", maskLoginDestination("+12025550101", false))
    }
}
