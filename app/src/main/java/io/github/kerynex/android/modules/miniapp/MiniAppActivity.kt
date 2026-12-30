package io.github.kerynex.android.modules.miniapp

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.*
import android.widget.*
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.core.managers.AgentManager
import io.github.kerynex.android.core.managers.UserManager
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import java.net.URLEncoder
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.*
import org.json.JSONObject

internal fun AppCompatActivity.content(view: View) {
  ViewCompat.setOnApplyWindowInsetsListener(view) { root, insets ->
    val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
    root.setPadding(safe.left, safe.top, safe.right, safe.bottom)
    insets
  }
  setContentView(view)
}

@AndroidEntryPoint
class MiniAppActivity : AppCompatActivity() {
  @Inject lateinit var agents: AgentManager
  @Inject lateinit var users: UserManager

  private var bridge: MiniAppBridge? = null
  private var web: WebView? = null
  private var ready = false
  private val scan = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    bridge?.deliverQrResult(if (RESULT_OK == result.resultCode) result.data?.getStringExtra(QrScannerActivity.RESULT_QR_DATA) else null)
  }

  companion object {
    const val EXTRA_AGENT_USER_ID = "agent_user_id"
    const val EXTRA_CONVERSATION_ID = "conversation_id"
    const val EXTRA_START_PARAM = "start_param"
    const val EXTRA_AGENT_NAME = "agent_name"
    const val EXTRA_PERMISSIONS = "permissions"
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val agent = intent.getIntExtra(EXTRA_AGENT_USER_ID, 0)
    if (0 >= agent) {
      finish()
      return
    }
    val name = intent.getStringExtra(EXTRA_AGENT_NAME)
      .orEmpty()
    val heading = navigationRow()
    val back = heading.putBack { bridge?.dispatchEvent("back_button_pressed") }
    val button = action("", true) { bridge?.dispatchEvent("main_button_pressed") }
    val loading = label(caption(R.string.loading))
      .center()
    val frame = FrameLayout(this)
    back.isVisible = false
    button.isVisible = false
    val activity = this
    content(column()
      .apply {
        this.put(heading
          .apply {
            this.grow(label(name, 18, bold = true)
              .single()
              .apply { this.pad(16, 8) })
            this.put(iconButton(Glyph.CLOSE, R.string.miniapp_close) { finish() })
          })
        this.grow(frame)
        this.put(button)
      })
    frame.addView(loading, MATCH_PARENT, MATCH_PARENT)
    onBackPressedDispatcher.addCallback(this) {
      if (back.isVisible && back.isEnabled) {
        back.performClick()
      } else {
        finish()
      }
    }
    lifecycleScope.launch {
      try {
        val data = withContext(Dispatchers.IO) {
          agents.getMiniAppLaunchData(agent, intent.getLongExtra(EXTRA_CONVERSATION_ID, 0), intent.getStringExtra(EXTRA_START_PARAM)
            .orEmpty())
        }
        val profile = withContext(Dispatchers.IO) { users.getCachedMyProfile() }
        val user = JSONObject()
          .put("user_id", profile?.userId ?: 0)
          .put("username", profile?.username.orEmpty())
          .put("nickname", profile?.nickname.orEmpty())
          .put("avatar_url", profile?.avatarURL.orEmpty())
          .toString()
        val theme = MiniAppTheme.getThemeParams(colors)
        val address = data.miniAppURL.substringBefore('#') + "#kerynexAppData=" + URLEncoder.encode(data.initData, "UTF-8") +
          "&kerynexAppVersion=1.0&kerynexAppPlatform=android&kerynexAppThemeParams=" + URLEncoder.encode(theme, "UTF-8")
        val native = MiniAppBridge(activity, intent.getIntExtra(EXTRA_PERMISSIONS, 0), ::finish, {
          ready = true
          loading.isVisible = false
          bridge?.dispatchEvent("theme_changed", theme)
        }, { state ->
          button.run {
            isVisible = state.isVisible
            text = state.text
            isEnabled = state.isActive
            background = box(runCatching { Color.parseColor(state.color) }
              .getOrDefault(colors.primary), 20)
          }
        }, { state ->
          back.isVisible = state.isVisible
          back.isEnabled = state.isActive
        }, { text, _, _ ->
          startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text), null))
        }, { theme }, { user }, { scan.launch(Intent(activity, QrScannerActivity::class.java)) })
        bridge = native
        val browser = browser(address, native)
        web = browser
        frame.addView(browser, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        browser.loadUrl(address)
        delay(10.seconds)
        if (!ready) {
          loading.setText(R.string.miniapp_loading_slow)
          native.dispatchEvent("load_timeout")
        }
      } catch (x: Throwable) {
        ensureActive()
        loading.text = getString(R.string.miniapp_open_failed)
      }
    }
  }

  @android.annotation.SuppressLint("SetJavaScriptEnabled")
  private fun browser(address: String, native: MiniAppBridge): WebView {
    val origin = Uri.parse(address)
    require(null != origin.host && origin.scheme in listOf("https", "http"))
    fun same(uri: Uri) = origin.scheme == uri.scheme && origin.host == uri.host && origin.port == uri.port
    return WebView(this)
      .apply {
        this.settings.run {
          this.javaScriptEnabled = true
          this.domStorageEnabled = true
          this.mediaPlaybackRequiresUserGesture = false
          this.allowFileAccess = false
          this.allowContentAccess = false
        }
        this.addJavascriptInterface(native, "KerynexBridgeNative")
        native.attachWebView(this)
        this.webViewClient = object : WebViewClient() {
          override fun onPageFinished(view: WebView, url: String) {
            if (same(Uri.parse(url))) {
              view.evaluateJavascript(MiniAppBridge.BRIDGE_JS, null)
            }
          }

          override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (same(request.url)) {
              return false
            }
            if (request.isForMainFrame && request.url.scheme in listOf("http", "https", "mailto", "tel", "kerynex")) {
              runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
            }
            return true
          }
        }
        this.webChromeClient = WebChromeClient()
      }
  }

  override fun onDestroy() {
    bridge?.detach()
    bridge = null
    web?.run {
      removeJavascriptInterface("KerynexBridgeNative")
      stopLoading()
      (parent as? ViewGroup)?.removeView(this)
      destroy()
    }
    web = null
    super.onDestroy()
  }
}
