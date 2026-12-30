package io.github.kerynex.android.ui.screens.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kerynex.android.R
import io.github.kerynex.android.ui.theme.KerynexTheme
import org.junit.Rule
import org.junit.Test

class PushAvailabilityNoteTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun unconfiguredBuildExplainsSyncFallback() = verify(false, R.string.push_not_configured, R.string.push_requires_service)

    @Test
    fun configuredBuildDoesNotPromiseDelivery() = verify(true, R.string.push_requires_service, R.string.push_not_configured)

    private fun verify(configured: Boolean, expected: Int, unexpected: Int) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.setContent { KerynexTheme { PushAvailabilityNote(configured) } }
        compose.onNodeWithText(context.getString(expected)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(unexpected)).assertDoesNotExist()
    }
}
