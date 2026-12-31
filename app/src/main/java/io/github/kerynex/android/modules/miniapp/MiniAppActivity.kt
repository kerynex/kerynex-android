package io.github.kerynex.android.modules.miniapp

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.*
import android.widget.*
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.core.managers.AgentManager
import io.github.kerynex.android.core.managers.UserManager
import io.github.kerynex.android.ktv.dpi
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
  private var loadingJob: Job? = null
  private var scanning: MiniAppBridge? = null
  private val scan = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    val target = scanning
    scanning = null
    if (null != target && target === bridge) {
      target.deliverQrResult(if (RESULT_OK == result.resultCode) result.data?.getStringExtra(QrScannerActivity.RESULT_QR_DATA) else null)
    }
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
    val loading = loadingIndicator()
    val message = label()
      .center()
    val feedback = column()
      .apply {
        this.gravity = Gravity.CENTER
        this.pad(24, 12)
        this.put(message)
      }
    val frame = FrameLayout(this)
    val activity = this
    content(column()
      .apply {
        this.setBackgroundColor(colors.background)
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
    frame.addView(loading, FrameLayout.LayoutParams(48.dpi, 48.dpi, Gravity.CENTER))
    frame.addView(feedback, MATCH_PARENT, MATCH_PARENT)
    onBackPressedDispatcher.addCallback(this) {
      if (back.isVisible && back.isEnabled) {
        back.performClick()
      } else {
        finish()
      }
    }
    fun report(problem: Int) {
      if (R.string.miniapp_open_failed == problem) {
        loadingJob?.cancel()
        releaseBrowser()
        back.isVisible = false
        button.isVisible = false
      }
      loading.isVisible = false
      message.setText(problem)
      feedback.isVisible = true
    }
    suspend fun open() {
      var ready = false
      try {
        val data = withContext(Dispatchers.IO) {
          agents.getMiniAppLaunchData(agent, intent.getLongExtra(EXTRA_CONVERSATION_ID, 0), intent.getStringExtra(EXTRA_START_PARAM)
            .orEmpty())
        }
        val profile = withContext(Dispatchers.IO) { users.getCachedMyProfile() }
        if (isFinishing || isDestroyed) {
          return
        }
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
          loadingJob?.cancel()
          loading.isVisible = false
          feedback.isVisible = false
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
        }, { theme }, { user }, {
          scanning = bridge
          scan.launch(Intent(activity, QrScannerActivity::class.java))
        })
        bridge = native
        val browser = browser(address, native) {
          if (!ready) {
            report(R.string.miniapp_open_failed)
          }
        }
        web = browser
        frame.addView(browser, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        browser.loadUrl(address)
        delay(10.seconds)
        if (!ready && bridge === native && !isFinishing && !isDestroyed) {
          report(R.string.miniapp_loading_slow)
          native.dispatchEvent("load_timeout")
        }
      } catch (x: Throwable) {
        currentCoroutineContext()
          .ensureActive()
        if (!isFinishing && !isDestroyed) {
          report(R.string.miniapp_open_failed)
        }
      }
    }
    fun reload() {
      loadingJob?.cancel()
      releaseBrowser()
      back.isVisible = false
      button.isVisible = false
      feedback.isVisible = false
      loading.isVisible = true
      loadingJob = lifecycleScope.launch { open() }
    }
    feedback.put(action(caption(R.string.retry), click = ::reload), width = WRAP_CONTENT, gap = 8)
    reload()
  }

  @android.annotation.SuppressLint("SetJavaScriptEnabled")
  private fun browser(address: String, native: MiniAppBridge, failed: () -> Unit): WebView {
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
          private fun failPage(view: WebView, request: WebResourceRequest) {
            if (request.isForMainFrame) {
              // Let WebView finish dispatching this callback before disposing the failed page.
              view.post {
                if (web === view && bridge === native && !isFinishing && !isDestroyed) {
                  failed()
                }
              }
            }
          }

          override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            failPage(view, request)
          }

          override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            failPage(view, request)
          }

          override fun onPageFinished(view: WebView, url: String) {
            if (web === view && bridge === native && same(Uri.parse(url))) {
              view.evaluateJavascript(MiniAppBridge.BRIDGE_JS, null)
            }
          }

          override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (web !== view || bridge !== native) {
              return true
            }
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

  private fun releaseBrowser() {
    scanning = null
    bridge?.detach()
    bridge = null
    val browser = web
    web = null
    browser?.run {
      removeJavascriptInterface("KerynexBridgeNative")
      stopLoading()
      (parent as? ViewGroup)?.removeView(this)
      destroy()
    }
  }

  override fun onDestroy() {
    loadingJob?.cancel()
    loadingJob = null
    releaseBrowser()
    super.onDestroy()
  }
}
