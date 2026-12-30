package io.github.kerynex.android.modules.login

import android.widget.EditText
import io.github.kerynex.android.*
import io.github.kerynex.android.widgets.*
import org.junit.Assert.*
import org.junit.Test

class RecoveryFormTest {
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
      val fields = host.front.tree().filterIsInstance<EditText>().toList()
      val save = host.front.text(host.getString(R.string.login_reset_save))!!
      fields.first().setText("Password9")
      fields.last().setText("Password8")
      assertFalse(save.isEnabled)
      fields.last().setText("Password9")
      assertTrue(save.isEnabled)
    }
  }
}
