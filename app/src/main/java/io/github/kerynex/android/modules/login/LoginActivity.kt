package io.github.kerynex.android.modules.login

import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.ktv.dpf
import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*

internal class LoginActivity : BaseActivity(Routes.LOGIN) {
  override val rootFromBottom = true
  override val resizeForKeyboard = true
  private var login: LoginPresenter? = null
  private val presenter get() = checkNotNull(login)
  private val taps = ArrayDeque<Long>()
  private lateinit var card: LoginOptions
  private var options: LoginOptions? = null
  private var pageStarted = false
  private var authenticating = false
  private val authenticateOnce = Runnable {
    if (pageStarted && isCurrentPage() && lifetime.isActive && !host.isFinishing && !host.isDestroyed) {
      host.authenticate(true)
    }
  }
  private var last: LoginUiState? = null
  private var currentState = LoginUiState()
  private var verification = false
  private var passwordMode = true
  private var email = ""
  private var phone = ""
  private var country = "+86"
  private var config: AlertDialog? = null
  private var update: (LoginUiState) -> Unit = {}

  override fun onCreateView(): View = with(host) {
    val content = column()
      .apply {
        this.gravity = Gravity.CENTER
        this.clipToPadding = false
        this.pad(22, 24)
        this.put(ImageView(host)
          .apply {
            this.setImageResource(R.drawable.ic_kerynex_logo)
            this.setColorFilter(colors.primary)
            this.elevation = 6.dpf
            this.contentDescription = getString(R.string.app_name)
            this.press(colors.surface, 22) {
              val now = SystemClock.elapsedRealtime()
              while (taps.isNotEmpty() && 5000 < now - taps.first()) {
                taps.removeFirst()
              }
              taps.add(now)
              if (5 <= taps.size) {
                taps.clear()
                login?.showServerConfig()
              }
            }
            this.pad(10, 10)
          }, 82.dpi, 82.dpi)
        this@LoginActivity.card = this.put(LoginOptions(host)
          .apply {
            this.background = box(colors.surface, 26, colors.outlineVariant)
            this.elevation = 4.dpf
            this.pad(20, 20)
          }, gap = 26)
        this.put(action(caption(R.string.service_notice)) {
          this@LoginActivity.show(
            AlertDialog.Builder(host)
              .setTitle(R.string.service_notice)
              .setMessage(listOf(R.string.service_privacy, R.string.service_policy, R.string.qr_privacy)
                .joinToString("\n\n") { getString(it) })
              .setPositiveButton(android.R.string.ok, null)
          )
        })
      }
    render(currentState)
    lifetime.launch {
      val instance = withContext(Dispatchers.IO) { providers.login.get() }
      login = own(instance)
      instance.start()
      if (lifetime.isActive) {
        watch(client.get().features) {
          val available = it?.verification ?: false
          if (verification != available) {
            render(presenter.uiState.value, available)
          }
        }
        watch(presenter.uiState) { render(it) }
      }
    }
    val viewport = LoginViewport(host)
    viewport.addView(content, MATCH_PARENT, WRAP_CONTENT)
    scroll(viewport)
      .apply {
        this.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(colors.primaryContainer, colors.background, colors.tertiaryContainer))
      }
  }

  override fun onStart() {
    pageStarted = true
    super.onStart()
  }

  override fun onStop() {
    pageStarted = false
    card.removeCallbacks(authenticateOnce)
    authenticating = false
    options?.finishMotion()
    card.finishMotion()
    super.onStop()
  }

  override fun onDestroy() {
    config?.setOnDismissListener(null)
    config = null
    update = {}
    super.onDestroy()
  }

  internal fun render(state: LoginUiState, canVerify: Boolean = verification): Unit = with(host) {
    if (state.isLoggedIn) {
      if (pageStarted && !authenticating) {
        authenticating = card.post(authenticateOnce)
      }
      return@with
    }
    if (authenticating) {
      card.removeCallbacks(authenticateOnce)
      authenticating = false
    }
    if (state.showServerConfig && null == config) {
      val address = field(R.string.login_server_address_hint, InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_CLASS_TEXT)
      address.setText(state.serverApiBaseURL)
      val form = column()
        .apply {
          this.pad(22, 12)
          this.put(label(caption(R.string.login_server_sheet_desc)))
          this.put(address, gap = 12)
          this.put(label(getString(R.string.login_server_default, state.defaultServerApiBaseURL), 14), gap = 10)
          this.put(label(caption(R.string.login_ws_derived), 14), gap = 6)
        }
      config = show(
        AlertDialog.Builder(host)
          .setTitle(R.string.login_server_address)
          .setView(form)
          .setNegativeButton(R.string.cancel, null)
          .setNeutralButton(R.string.login_server_reset) { _, _ -> presenter.resetServerConfig() }
          .setPositiveButton(R.string.login_server_save, null)
      )
        .also { dialog ->
          dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener {
              presenter.saveServerApiBaseURL(address.text.toString()
                .trim())
            }
          dialog.setOnDismissListener {
            if (dialog === config && lifetime.isActive) {
              config = null
              presenter.hideServerConfig()
            }
          }
        }
    } else if (!state.showServerConfig) {
      config?.dismiss()
    }
    if (currentState.serverConfigError != state.serverConfigError) {
      state.serverConfigError?.let { notice(getString(it)) }
    }
    currentState = state
    val previous = last
    val shape = if (state.configLoading) {
      LoginUiState()
    } else {
      state.copy(codeFailures = 0, isLoading = false, error = null, countdown = 0, showServerConfig = false, serverConfigError = null)
    }
    val methodsChanged = verification != canVerify && shape.configLoaded && LoginStep.INPUT_IDENTITY == shape.step
    verification = canVerify
    if (previous != shape || methodsChanged) {
      last = shape
      options?.finishMotion()
      options = null
      update = {}
      val panel = column()
      when {
        state.configLoading                        -> panel.put(FrameLayout(host)
          .apply {
            this.minimumHeight = 220.dpi
            this.addView(loadingIndicator(R.string.login_loading_config), FrameLayout.LayoutParams(48.dpi, 48.dpi, Gravity.CENTER))
          })
        !state.configLoaded                        -> problem(panel, R.string.login_config_failed)
        !state.phoneEnabled && !state.emailEnabled -> problem(panel, R.string.login_no_method)
        else                                       -> form(panel, state)
      }
      val forward = null == previous || shape.stage() > previous.stage() ||
        (shape.stage() == previous.stage() && shape.useEmail)
      val slide = null != previous && previous.configLoaded && shape.configLoaded &&
        (shape.stage() != previous.stage() || shape.useEmail != previous.useEmail)
      card.replace(panel, forward, slide)
    }
    update(state)
  }

  private fun LoginUiState.stage() = when (step) {
    LoginStep.INPUT_IDENTITY -> if (resetting) 1 else 0
    LoginStep.INPUT_CODE     -> 2
    LoginStep.NEW_PASSWORD   -> 3
  }

  private fun problem(panel: LinearLayout, message: Int) = with(host) {
    panel.put(label(caption(message))
      .center())
    panel.put(action(caption(R.string.retry), true, presenter::retryClientConfig), gap = 12)
    panel.put(action(caption(R.string.login_server_address), click = presenter::showServerConfig))
  }

  private fun form(panel: LinearLayout, state: LoginUiState): Unit = with(host) {
    val identity = LoginStep.INPUT_IDENTITY == state.step
    val code = LoginStep.INPUT_CODE == state.step
    val recovering = identity && state.resetting && state.useEmail && verification
    if (!identity) {
      val title = if (code) R.string.login_code_title else R.string.login_reset_new
      val description = if (code) getString(R.string.login_code_sent_to, state.codeDestination) else caption(R.string.login_reset_policy)
      panel.put(label(caption(title), 22, bold = true))
      panel.put(label(description, 14, colors.onSurfaceVariant), gap = 8)
    } else if (recovering) {
      panel.put(label(caption(R.string.login_recover), 22, bold = true))
    } else if (state.resetEmail.isNotBlank()) {
      email = state.resetEmail
      panel.put(label(caption(R.string.login_reset_done), 14, colors.primary))
    }
    val controls = panel.put(row(), gap = if (0 == panel.childCount) 0 else 16)
    if (identity && !state.useEmail) {
      controls.put(action(country) {
        choose(R.string.login_select_country_code, listOf("+86", "+1", "+44", "+81", "+82", "+65", "+61")
          .map { value ->
            value to {
              country = value
              (controls.getChildAt(0) as TextView).text = value
            }
          })
      })
    }
    val input = when {
      code           -> LoginCodeInput(host)
      !identity      -> field(R.string.login_reset_new, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
      state.useEmail -> field(R.string.login_email_placeholder, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, floating = true)
      else           -> field(R.string.login_phone_placeholder, InputType.TYPE_CLASS_PHONE, floating = true)
    }
    controls.grow(if (identity || code) input else passwordRow(input))
    if (identity) {
      input.setText(if (state.useEmail) email else phone)
    }
    input.doAfterTextChanged {
      if (identity) {
        if (state.useEmail) {
          email = it.toString()
        } else {
          phone = it.toString()
        }
      }
      update(currentState)
    }
    var failures = state.codeFailures
    val methods = panel.put(LoginOptions(host))
    options = methods
    fun showOptions(usePassword: Boolean) {
      val section = column()
      val password = field(if (identity) R.string.login_password_placeholder else R.string.login_reset_again,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
      val needsSecret = !code && (!identity || usePassword)
      if (needsSecret) {
        section.put(passwordRow(password), gap = 12)
      }
      fun valid() = if (state.useEmail) isValidEmailIdentity(email) else isValidPhoneIdentity(phone)
      fun address() = if (state.useEmail) email.trim() else country + phone.trim()
      val error = section.put(label("", 14, colors.error), gap = 10)
      val submit = section.put(progressButton(R.string.login_with_password) {
        input.hideIme()
        password.hideIme()
        when {
          code        -> presenter.verifyCode(input.text.toString())
          !identity   -> presenter.confirmReset(input.text.toString())
          recovering  -> presenter.requestReset(address())
          usePassword -> presenter.loginWithPassword(address(), password.text.toString())
          else        -> presenter.requestCode(address())
        }
      }, gap = 14)
      val signingIn = identity && !recovering
      val canRecover = signingIn && verification && usePassword && state.emailEnabled
      val start = when {
        code       -> loginLink(R.string.login_resend_now, Gravity.START, presenter::resendCode)
        canRecover -> loginLink(R.string.login_forgot, Gravity.START) {
          if (state.useEmail && valid()) {
            presenter.requestReset(address())
          } else {
            presenter.beginReset()
          }
        }
        else       -> null
      }
      val end = when {
        !signingIn   -> loginLink(R.string.back, Gravity.END) { interceptBack() }
        verification -> {
          val method = if (usePassword) R.string.login_use_code else R.string.login_use_password
          loginLink(method, Gravity.END) {
            if (!currentState.isLoading) {
              passwordMode = !usePassword
              if (password.hasFocus()) {
                input.requestFocus()
              }
              showOptions(passwordMode)
            }
          }
        }
        else         -> null
      }
      if (null != end) {
        section.put(LoginLinks(host), gap = 4)
          .bind(start, end)
      }
      val alternate = if (signingIn && state.phoneEnabled && state.emailEnabled) {
        val method = if (state.useEmail) R.string.login_use_phone else R.string.login_use_email
        section.put(loginLink(method, Gravity.CENTER, presenter::toggleLoginMethod), width = WRAP_CONTENT)
          .also { (it.layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL }
      } else {
        null
      }
      update = { current ->
        if (input is LoginCodeInput) {
          input.isEnabled = !current.isLoading
          if (current.codeFailures > failures) {
            failures = current.codeFailures
            input.invalid = true
            input.shakeError()
          } else if (null == current.error) {
            input.invalid = false
          }
        }
        error.text = current.error?.let { getString(it) }
        error.isVisible = null != current.error && (R.string.login_verify_failed != current.error || (input is LoginCodeInput && input.invalid))
        submit.loading = current.isLoading
        submit.isEnabled = when {
          code      -> 6 == input.length()
          !identity -> validResetPassword(input.text.toString()) && input.text.toString() == password.text.toString()
          else      -> valid() && (!usePassword || password.text.isNotBlank())
        }
        submit.setText(when {
          code              -> R.string.login_verify
          !identity         -> R.string.login_reset_save
          usePassword       -> R.string.login_with_password
          else              -> R.string.login_send_code
        })
        start?.isEnabled = !current.isLoading && (!code || 0 == current.countdown)
        if (code) {
          start?.text = if (0 < current.countdown) getString(R.string.login_resend_seconds, current.countdown) else getString(R.string.login_resend_now)
        }
        end?.isEnabled = !current.isLoading
        alternate?.isEnabled = !current.isLoading
      }
      password.doAfterTextChanged { update(currentState) }
      input.setOnEditorActionListener(null)
      input.imeOptions = EditorInfo.IME_ACTION_NEXT
      val done = if (needsSecret) password else input
      done.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
      done.setOnEditorActionListener { _, action, _ ->
        EditorInfo.IME_ACTION_DONE == action && submit.isEnabled && submit.performClick()
      }
      update(currentState)
      methods.replace(section, usePassword)
    }
    showOptions(!recovering && (passwordMode || !verification))
  }

  private fun loginLink(title: Int, edge: Int, click: () -> Unit) = with(host) {
    action(caption(title), click = click)
      .apply {
        this.gravity = edge or Gravity.CENTER_VERTICAL
        this.minHeight = 0
        this.maxLines = 1
        this.textSize = 14f
        this.pad(16, 8)
        this.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 2, TypedValue.COMPLEX_UNIT_SP)
      }
  }

  private fun passwordRow(editor: EditText): FrameLayout = with(host) {
    val glyph = PasswordVisibilityDrawable(colors.onSurfaceVariant)
    val toggle = ImageButton(host)
    fun refresh() {
      val masked = null != editor.transformationMethod
      val description = if (masked) R.string.login_show_password else R.string.login_hide_password
      toggle.contentDescription = getString(description)
      toggle.setTag(R.id.localized_description, description)
      glyph.setMasked(masked)
    }
    toggle.run {
      scaleType = ImageView.ScaleType.CENTER
      setImageDrawable(glyph)
      press(radius = 24) {
        val start = editor.selectionStart
        val end = editor.selectionEnd
        editor.transformationMethod = if (null == editor.transformationMethod) PasswordTransformationMethod.getInstance() else null
        if (0 <= start && 0 <= end) {
          editor.setSelection(start, end)
        }
        refresh()
      }
      pad(0, 0)
    }
    refresh()
    editor.setPaddingRelative(16.dpi, editor.paddingTop, 54.dpi, editor.paddingBottom)
    FrameLayout(host)
      .apply {
        this.addView(editor, MATCH_PARENT, WRAP_CONTENT)
        this.addView(toggle, FrameLayout.LayoutParams(48.dpi, 48.dpi, Gravity.END or Gravity.CENTER_VERTICAL))
      }
  }

  override fun interceptBack(): Boolean {
    val state = login?.uiState?.value ?: return false
    if (LoginStep.INPUT_IDENTITY == state.step && !state.resetting) {
      return false
    }
    if (!state.isLoading) {
      passwordMode = true
      presenter.goBack()
    }
    return true
  }
}
