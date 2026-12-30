package io.github.kerynex.android.modules.login

import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import io.github.kerynex.android.*
import io.github.kerynex.android.widgets.*
import org.junit.Assert.*
import org.junit.Test

class RecoveryFormTest {
  @Test
  fun onlyIdentityFloatsAndPasswordTogglePreservesSelection() = onHost {
    awaitView("login ready") { null == front.text(getString(R.string.login_loading_config)) }
    onActivity { host ->
      val page = host.stack.currentActivity as LoginActivity
      val form = LoginUiState(configLoading = false, configLoaded = true, phoneEnabled = true, emailEnabled = true)
      for (email in listOf(false, true)) {
        page.render(form.copy(useEmail = email))
        val identity = host.front.tree()
          .filterIsInstance<FloatingField>()
          .single()
        val placeholder = if (email) R.string.login_email_placeholder else R.string.login_phone_placeholder
        assertEquals(host.getString(placeholder), identity.hint.toString())
        val password = host.front.tree()
          .filterIsInstance<EditText>()
          .single { it !== identity }
        assertEquals(host.getString(R.string.login_password_placeholder), password.hint.toString())
        assertEquals(password.paddingTop, password.paddingBottom)
        val eye = host.button(R.string.login_show_password) as ImageButton
        assertTrue(eye.drawable is PasswordVisibilityDrawable)
        val gravity = (eye.layoutParams as FrameLayout.LayoutParams).gravity
        assertEquals(Gravity.CENTER_VERTICAL, gravity and Gravity.VERTICAL_GRAVITY_MASK)
        password.setText("Password9")
        password.setSelection(2, 6)
        assertTrue(eye.performClick())
        assertNull(password.transformationMethod)
        host.front.refreshTranslations()
        assertSame(eye, host.button(R.string.login_hide_password))
        assertEquals(2, password.selectionStart)
        assertEquals(6, password.selectionEnd)
        assertTrue(eye.performClick())
        assertTrue(password.transformationMethod is PasswordTransformationMethod)
        assertSame(eye, host.button(R.string.login_show_password))
        assertEquals(2, password.selectionStart)
        assertEquals(6, password.selectionEnd)
      }
    }
  }

  @Test
  fun verifyInputAndProgressSurviveStateChanges() = onHost {
    awaitView("login ready") { null == front.text(getString(R.string.login_loading_config)) }
    onActivity { host ->
      val page = host.stack.currentActivity as LoginActivity
      val form = LoginUiState(configLoading = false, configLoaded = true, emailEnabled = true, useEmail = true, step = LoginStep.INPUT_CODE)
      page.render(form)
      val code = host.front.tree()
        .filterIsInstance<LoginCodeInput>()
        .single()
      val submit = host.front.tree()
        .filterIsInstance<ProgressButton>()
        .single()
      code.setText("12345")
      assertFalse(submit.isEnabled)
      code.append("67")
      assertEquals("123456", code.text.toString())
      assertTrue(submit.isEnabled)
      page.render(form.copy(isLoading = true))
      assertTrue(submit.loading)
      assertFalse(submit.performClick())
      page.render(form.copy(codeFailures = 1, error = R.string.login_verify_failed))
      assertFalse(submit.loading)
      assertTrue(code.invalid)
      assertSame(code, host.front.tree()
        .filterIsInstance<LoginCodeInput>()
        .single())
      code.setText("222222")
      assertFalse(code.invalid)
      assertTrue(submit.isEnabled)
    }
  }

  @Test
  fun configurationFailureDisabledMethodsAndNewPasswordValidation() = onHost {
    awaitView("login ready") { null == front.text(getString(R.string.login_loading_config)) }
    onActivity { host ->
      val page = host.stack.currentActivity as LoginActivity
      page.render(LoginUiState(configLoading = false))
      assertNotNull(host.front.text(host.getString(R.string.login_config_failed)))
      assertNotNull(host.front.text(host.getString(R.string.retry)))
      page.render(LoginUiState(configLoading = false, configLoaded = true))
      assertNotNull(host.front.text(host.getString(R.string.login_no_method)))
      assertNotNull(host.front.text(host.getString(R.string.login_server_address)))
      page.render(LoginUiState(configLoading = false, configLoaded = true, emailEnabled = true, useEmail = true, step = LoginStep.NEW_PASSWORD))
      val fields = host.front.tree()
        .filterIsInstance<EditText>()
        .toList()
      assertFalse(fields.any { it is FloatingField })
      val save = host.front.tree()
        .filterIsInstance<ProgressButton>()
        .single()
      fields.first()
        .setText("Password9")
      fields.last()
        .setText("Password8")
      assertFalse(save.isEnabled)
      fields.last()
        .setText("Password9")
      assertTrue(save.isEnabled)
    }
  }
}
