package io.github.kerynex.android.ui.screens.miniapp

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kerynex.android.R
import io.github.kerynex.android.ui.theme.KerynexTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class QrScannerTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private var starts = 0
    private var closes = 0

    private fun show(unavailable: Boolean = false) {
        compose.setContent {
            KerynexTheme {
                ScanNotice(unavailable, onStart = { starts++ }, onClose = { closes++ })
            }
        }
    }

    @Test
    fun canCancelBeforeStartingCamera() {
        show()
        compose.onNodeWithText(context.getString(R.string.qr_privacy)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.cancel)).performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(0, starts)
            assertEquals(1, closes)
        }
    }

    @Test
    fun retryRequiresExplicitAction() {
        show(unavailable = true)
        compose.onNodeWithText(context.getString(R.string.qr_unavailable)).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, starts) }
        compose.onNodeWithText(context.getString(R.string.qr_start)).performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, starts)
            assertEquals(0, closes)
        }
    }
}
