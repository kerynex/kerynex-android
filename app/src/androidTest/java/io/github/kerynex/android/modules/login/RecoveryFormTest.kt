package io.github.kerynex.android.modules.login

import android.animation.ValueAnimator
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import io.github.kerynex.android.*
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.widgets.*
import org.junit.Assert.*
import org.junit.Test

class RecoveryFormTest {
  private fun onLogin(block: ActivityScenario<LauncherActivity>.() -> Unit) = onHost {
    onActivity { host ->
      if (host.stack.currentActivity !is LoginActivity) {
        host.authenticate(false)
      }
    }
    awaitView("login ready") {
      front.isLaidOut && front.tree()
        .none { getString(R.string.login_loading_config) == it.contentDescription }
    }
    block()
  }

  @Test
  fun recoveryAndCodeShareOneRowWhenAvailable() = onLogin {
    onActivity { host ->
      val page = host.stack.currentActivity as LoginActivity
      val form = LoginUiState(configLoading = false, configLoaded = true, emailEnabled = true, phoneEnabled = true)
      for (email in listOf(false, true)) {
        page.render(form.copy(useEmail = email), canVerify = true)
        val forgot = checkNotNull(host.front.text(host.getString(R.string.login_forgot)))
        val code = checkNotNull(host.front.text(host.getString(R.string.login_use_code)))
        val row = forgot.parent as LinearLayout
        assertSame(row, code.parent)
        assertEquals(LinearLayout.HORIZONTAL, row.orientation)
        assertTrue(row.indexOfChild(forgot) < row.indexOfChild(code))
        assertEquals(Gravity.START, forgot.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
        assertEquals(Gravity.END, code.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
        for (link in listOf(forgot, code)) {
          assertEquals(1, link.maxLines)
          assertEquals(WRAP_CONTENT, link.layoutParams.width)
          assertEquals(16.dpi, link.paddingStart)
          assertEquals(16.dpi, link.paddingEnd)
          assertEquals(8.dpi, link.paddingTop)
          assertEquals(8.dpi, link.paddingBottom)
        }
      }
      page.render(form.copy(useEmail = true, resetting = true), canVerify = true)
      assertNotNull(host.front.text(host.getString(R.string.login_recover)))
      assertEquals(1, host.front.tree().filterIsInstance<EditText>().count())
      assertNotNull(host.front.text(host.getString(R.string.login_send_code)))
      page.render(form, canVerify = false)
      assertNull(host.front.text(host.getString(R.string.login_forgot)))
      assertNull(host.front.text(host.getString(R.string.login_use_code)))
    }
  }

  @Test
  fun recoverySlidesThroughTheStepsAndReversesInsideOneCard() = onLogin {
    onActivity { host ->
      val page = host.stack.currentActivity as LoginActivity
      val form = LoginUiState(configLoading = false, configLoaded = true, emailEnabled = true, useEmail = true)
      page.render(form, canVerify = true)
      val card = host.front.tree()
        .filterIsInstance<LoginOptions>()
        .first()
      val direction = if (View.LAYOUT_DIRECTION_LTR == card.layoutDirection) 1f else -1f
      fun step(state: LoginUiState, forward: Boolean) {
        page.render(state, canVerify = true)
        assertEquals(1, card.childCount)
        val panel = card.getChildAt(0)
        if (ValueAnimator.areAnimatorsEnabled()) {
          val offset = 22.dpi * direction * if (forward) 1f else -1f
          assertEquals(offset, panel.translationX, 1f)
        }
        card.finishMotion()
        assertEquals(0f, panel.translationX, 0f)
        assertEquals(1f, panel.alpha, 0f)
        if (state.resetting) {
          val back = checkNotNull(host.front.text(host.getString(R.string.back)))
          assertTrue(back.parent is LoginLinks)
          assertEquals(Gravity.END, back.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
          assertEquals(WRAP_CONTENT, back.layoutParams.width)
        }
      }
      val recovery = form.copy(resetting = true)
      step(recovery, true)
      step(recovery.copy(step = LoginStep.INPUT_CODE), true)
      step(recovery.copy(step = LoginStep.NEW_PASSWORD), true)
      step(form, false)
      assertNotNull(host.front.text(host.getString(R.string.login_forgot)))
      assertNull(host.front.text(host.getString(R.string.back)))
    }
  }

  @Test
  fun onlyIdentityFloatsAndPasswordTogglePreservesSelection() = onLogin {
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
  fun verifyInputAndProgressSurviveStateChanges() = onLogin {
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
  fun configurationFailureDisabledMethodsAndNewPasswordValidation() = onLogin {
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
