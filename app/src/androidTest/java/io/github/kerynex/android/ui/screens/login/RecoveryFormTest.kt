package io.github.kerynex.android.ui.screens.login

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kerynex.android.R
import io.github.kerynex.android.ui.theme.KerynexTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RecoveryFormTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private var submitted = ""

    private fun show(step: LoginStep, loaded: Boolean = true, enabled: Boolean = true) {
        compose.setContent {
            KerynexTheme {
                LoginContent(
                    uiState = LoginUiState(
                        step = step, configLoading = false, configLoaded = loaded,
                        emailEnabled = enabled, useEmail = true
                    ),
                    onLogoClick = {},
                    onReset = { submitted = it },
                    onRequestCode = { error("Unexpected login code request") },
                    onPasswordLogin = { _, _ -> error("Unexpected password login") },
                    onToggleMethod = {},
                    onConfirmReset = { submitted = it },
                    onVerify = {},
                    onBack = {},
                    onResend = {},
                    onClearError = {},
                    onRetryConfig = { submitted = "retry" },
                    onOpenServerConfig = { submitted = "address" }
                )
            }
        }
    }

    @Test
    fun configFailureOffersRetryWithoutChangingServer() {
        show(LoginStep.INPUT_IDENTITY, loaded = false, enabled = false)
        compose.onNodeWithText(context.getString(R.string.login_config_failed)).assertExists()
        compose.onNodeWithText(context.getString(R.string.login_no_method)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.retry)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals("retry", submitted) }
    }

    @Test
    fun disabledMethodsStillAllowChangingServer() {
        show(LoginStep.INPUT_IDENTITY, enabled = false)
        compose.onNodeWithText(context.getString(R.string.login_no_method)).assertExists()
        compose.onNodeWithText(context.getString(R.string.login_server_address)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals("address", submitted) }
    }

    @Test
    fun resetUsesTrimmedEmail() {
        show(LoginStep.INPUT_IDENTITY)
        val button = compose.onNodeWithText(context.getString(R.string.login_forgot))
        button.assertIsNotEnabled()
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("person@example.org ")
        button.assertIsEnabled().performScrollTo().performClick()
        compose.runOnIdle { assertEquals("person@example.org", submitted) }
    }

    @Test
    fun newPasswordRequiresMatchingConfirmation() {
        show(LoginStep.NEW_PASSWORD)
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("SampleValue1")
        fields[1].performTextInput("SampleValue2")
        val save = compose.onNodeWithText(context.getString(R.string.login_reset_save))
        save.assertIsNotEnabled()
        fields[1].performTextReplacement("SampleValue1")
        save.assertIsEnabled().performScrollTo().performClick()
        compose.runOnIdle { assertEquals("SampleValue1", submitted) }
    }
}
