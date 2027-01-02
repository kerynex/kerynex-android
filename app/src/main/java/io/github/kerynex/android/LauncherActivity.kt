package io.github.kerynex.android

import io.github.kerynex.android.widgets.refreshTranslations
import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.setPadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.KerynexCore
import io.github.kerynex.android.core.*
import io.github.kerynex.android.core.managers.AgentManager
import io.github.kerynex.android.core.managers.UserManager
import io.github.kerynex.android.ktv.widget.ActivityLayout
import io.github.kerynex.android.modules.agents.AgentAdminActivity
import io.github.kerynex.android.modules.chat.ChatActivity
import io.github.kerynex.android.modules.groups.*
import io.github.kerynex.android.modules.intro.IntroActivity
import io.github.kerynex.android.modules.login.LoginActivity
import io.github.kerynex.android.modules.main.HomeActivity
import io.github.kerynex.android.modules.miniapp.MiniAppActivity
import io.github.kerynex.android.modules.profile.EditProfileActivity
import io.github.kerynex.android.modules.profile.UserProfileActivity
import io.github.kerynex.android.modules.search.SearchActivity
import io.github.kerynex.android.modules.settings.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.util.NotificationHelper
import io.github.kerynex.android.widgets.*
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.*

private const val SEARCH_QUERIES = "search_queries"

@AndroidEntryPoint
class LauncherActivity : AppCompatActivity() {
  @Inject lateinit var providers: Providers
  @Inject lateinit var sync: Provider<SyncManager>
  @Inject lateinit var agents: Provider<AgentManager>
  @Inject lateinit var users: Provider<UserManager>
  @Inject lateinit var client: Provider<KerynexCore>
  @Inject lateinit var storage: SecureStorage
  @Inject lateinit var preferences: AppPreferences
  @Inject lateinit var notifications: Provider<NotificationHelper>
  @Inject lateinit var events: Provider<AppEventBus>

  private lateinit var pages: ActivityLayout
  private lateinit var fullscreen: FullscreenWindow
  private lateinit var reveal: ThemeReveal
  private var mountedNight = false
  private var started = false
  private var foreground: NotificationHelper? = null
  private var connected: SyncManager? = null
  @Inject lateinit var taskApi: Provider<io.github.kerynex.android.client.TaskApi>
  private var taskAlerts: Job? = null
  private var pending: NotificationDestination? = null
  private var session: String? = null
  private var resultOwner: BaseActivity? = null
  private var receive: ((Intent?) -> Unit)? = null
  private var permitted: ((Boolean) -> Unit)? = null
  private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
    val action = permitted
    permitted = null
    if (pages.currentActivity === resultOwner) {
      action?.invoke(allowed)
    }
  }
  private var photoOwner: BaseActivity? = null
  private var photoResult: (() -> Unit)? = null
  private val photoPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
    val action = photoResult
    val owner = photoOwner
    photoOwner = null
    photoResult = null
    if (pages.currentActivity === owner) {
      action?.invoke()
    }
  }
  private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
  private val result = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
    val action = receive
    receive = null
    if (pages.currentActivity === resultOwner) {
      action?.invoke(if (RESULT_OK == response.resultCode) response.data ?: Intent() else null)
    }
  }
  // A confirmed sign-out belongs to the session even when the user leaves Devices.
  private val signOutPresenter = lazy { providers.accountSecurity.get() }
  internal val signOutState get() = signOutPresenter.value.uiState

  internal fun signOut(allDevices: Boolean) {
    val owner = session ?: return
    if (signOutState.value.isSaving) {
      return
    }
    lifecycleScope.launch {
      val success = signOutPresenter.value.logout(allDevices, owner)
      if (session != owner || isDestroyed) {
        return@launch
      }
      if (success || !storage.hasTokens()) {
        authenticate(false)
      } else {
        notice(getString(R.string.request_error))
      }
    }
  }

  private val logout: () -> Unit = {
    runOnUiThread {
      if (!isDestroyed && !storage.hasTokens()) {
        authenticate(false)
      }
    }
  }

  internal fun prompt(page: BaseActivity, name: String, callback: (Boolean) -> Unit) {
    if (pages.currentActivity !== page) {
      return
    }
    if (PackageManager.PERMISSION_GRANTED == checkSelfPermission(name)) {
      callback(true)
    } else {
      resultOwner = page
      permitted = callback
      permission.launch(name)
    }
  }

  internal fun requestPhotos(page: BaseActivity, permissions: Array<String>, refresh: () -> Unit) {
    if (pages.currentActivity !== page || null != photoOwner) {
      return
    }
    photoOwner = page
    photoResult = refresh
    try {
      photoPermissions.launch(permissions)
    } catch (x: Throwable) {
      photoOwner = null
      photoResult = null
      notice(getString(R.string.avatar_album_failed))
    }
  }

  internal fun launch(page: BaseActivity, intent: Intent, callback: (Intent?) -> Unit) {
    if (pages.currentActivity !== page) {
      return
    }
    resultOwner = page
    receive = callback
    try {
      result.launch(intent)
    } catch (x: Throwable) {
      release(page)
      callback(null)
      notice(getString(R.string.error_unknown))
    }
  }

  internal fun release(page: BaseActivity) {
    fullscreen.release(page)
    if (page === photoOwner) {
      photoOwner = null
      photoResult = null
    }
    if (page === resultOwner) {
      resultOwner = null
      receive = null
      permitted = null
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    pages = ActivityLayout(this)
    fullscreen = FullscreenWindow(window, pages)
    reveal = ThemeReveal(pages)
    updateWindowTheme()
    // Keep the launch window until the account check selects a real page.
    pages.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
      override fun onPreDraw(): Boolean {
        if (null == pages.currentActivity) {
          return false
        }
        pages.viewTreeObserver.removeOnPreDrawListener(this)
        return true
      }
    })
    setContentView(pages)
    ViewCompat.setOnApplyWindowInsetsListener(pages) { view, value ->
      val page = pages.currentActivity as? BaseActivity
      if (null == page || !page.fullscreen) {
        val bars = fullscreen.contentInsets(value)
        val ime = value.getInsets(WindowInsetsCompat.Type.ime()).bottom
        val bottom = page?.insets(value, bars.bottom, ime) ?: bars.bottom
        view.setPadding(bars.left, bars.top, bars.right, bottom)
      }
      value
    }
    pages.onActivityChanged = { page, opening ->
      fullscreen.select(page as? BaseActivity, opening, started)
      val adjustment = if (page is BaseActivity && page.resizeForKeyboard) {
        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
      } else {
        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
      }
      val mode = window.attributes.softInputMode
      if (adjustment != (mode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)) {
        window.setSoftInputMode((mode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv()) or adjustment)
      }
      ViewCompat.requestApplyInsets(pages)
      false
    }
    onBackPressedDispatcher.addCallback(this) {
      reveal.cancel()
      val active = pages.currentActivity as? BaseActivity
      if ((active?.interceptBack() ?: false) || pages.onBackPressed()) {
        return@addCallback
      }
      // Keep the selected tab alive without backgrounding a deep link caller's task.
      if (active is HomeActivity && moveTaskToBack(false)) {
        return@addCallback
      }
      if (active is LoginActivity) {
        pages.dismissRoot { finish() }
      } else {
        finish()
      }
    }
    pending = NotificationDestination.from(intent)
    lifecycleScope.launch {
      val account = async(Dispatchers.IO) { storage.hasTokens() && 0 < storage.getUserId() }
      (application as KerynexApp).themeReady.await()
      // Before onStart AppCompat can update resources without a configuration callback.
      refreshNightMode()
      val signedIn = account.await()
      val previous = savedInstanceState?.takeIf { signedIn && storage.notificationSession() == it.getString("session") }
      if (!signedIn && !preferences.currentSettings().introCompleted) {
        pages.bind(IntroActivity(savedInstanceState?.getInt("intro_page") ?: 0), emptyList())
        if (started) {
          pages.start()
        }
      } else {
        val restored = previous?.getStringArrayList("stack")
          ?.drop(1)
          .orEmpty()
        authenticate(signedIn, restored)
        val queries = previous?.getBundle(SEARCH_QUERIES)
        if (null != queries && restored == pages.routes.drop(1)) {
          forEachSearch { page ->
            queries.getString(page.route)
              ?.let { page.query = it }
          }
        }
      }
      pages.doOnPreDraw {
        pages.post {
          if (!isDestroyed) {
            (application as KerynexApp).contentDrawn()
            if (signedIn) {
              // Existing installations must not see the tour after a later sign-out.
              lifecycleScope.launch {
                if (!preferences.currentSettings().introCompleted) {
                  rememberIntro()
                }
              }
            }
            observeEvents()
          }
        }
      }
    }
  }

  private suspend fun rememberIntro() {
    try {
      preferences.completeIntro()
    } catch (x: Throwable) {
      currentCoroutineContext().ensureActive()
      if (x !is java.io.IOException) {
        throw x
      }
      // A failed preference write must not prevent sign-in.
      android.util.Log.w("LauncherActivity", "Could not save intro completion", x)
    }
  }

  internal fun finishIntro(page: IntroActivity) {
    lifecycleScope.launch {
      rememberIntro()
      if (pages.currentActivity === page) {
        authenticate(false)
      }
    }
  }

  private fun observeEvents() {
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        events.get()
          .cardActionAnswered()
          .collect { answer ->
            if (answer.showAlert) {
              AlertDialog.Builder(this@LauncherActivity)
                .setMessage(answer.text)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            } else {
              notice(answer.text)
            }
          }
      }
    }
  }

  internal fun authenticate(signedIn: Boolean, restored: List<String> = emptyList()) {
    reveal.cancel()
    currentFocus?.hideIme()
    session = if (signedIn) storage.notificationSession() else null
    if (!signedIn) {
      foreground?.isForeground = false
      foreground = null
    }
    taskAlerts?.cancel()
    val target = if (signedIn) pending?.routeFor(storage) else null
    val taskId = if (target != null) pending?.taskId else null
    pending = null
    val stack = if (null != target) listOf(target) else restored
    // Old saved stacks can include the former Settings and Group chats landing pages.
    val section = when (stack.firstOrNull()) {
      Routes.AGENT_SEARCH   -> Routes.AGENT_SEARCH
      Routes.GROUP_CHATS    -> Routes.GROUP_CHATS
      Routes.FRIEND_REQUESTS -> Routes.FRIEND_REQUESTS
      Routes.SETTINGS,
      Routes.ACCOUNT_SECURITY,
      Routes.DEVICES,
      Routes.EDIT_PROFILE,
      Routes.NOTIFICATION_SETTINGS,
      Routes.BLOCKED_USERS,
      Routes.LANGUAGE_SETTINGS,
      Routes.CACHE,
      Routes.ABOUT          -> Routes.SETTINGS
      else                  -> stack.firstOrNull()
        ?.substringBefore('/')
        ?.takeIf { Routes.AGENT_ADMIN == it }
    }
    val root = if (signedIn) HomeActivity(section) else LoginActivity()
    // Restore the caller before binding its search callbacks. Never keep the previous host alive.
    val restoredPages = buildList<BaseActivity> {
      for (route in stack) {
        val caller = lastOrNull() ?: root
        page(route, caller)?.let { add(it) }
      }
    }
    pages.replaceRoot(root, restoredPages, started)
    if (signedIn) {
      NotificationSession.current(storage)?.let { login ->
        if (taskId != null) (pages.currentActivity as? BaseActivity)?.requestReview(taskId)
        taskAlerts = lifecycleScope.launch(Dispatchers.IO) {
          val helper = notifications.get()
          helper.scheduleTasks(login)
          repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive && login.matches(storage)) {
              try {
                helper.refreshTasks(login, taskApi.get())
              } catch (_: Exception) {
                ensureActive()
              }
              delay(8000)
            }
          }
        }
      }
    }
    if (signedIn) {
      val owner = session
      lifecycleScope.launch {
        val manager = withContext(Dispatchers.IO) { sync.get() }
        if (owner == session) {
          manager.onForceLogout = logout
          connected = manager
        }
      }
      markForeground()
      handleDeepLink(intent)
      if (33 <= Build.VERSION.SDK_INT && PackageManager.PERMISSION_GRANTED != checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)) {
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  internal fun hasPreviousRoute(route: String) = pages.routes.run { getOrNull(lastIndex - 1) == route }

  internal fun navigate(route: String) {
    (pages.currentActivity as? BaseActivity)?.navigateTo(route)
  }

  internal fun page(route: String, caller: BaseActivity? = pages.currentActivity as? BaseActivity): BaseActivity? = when (route.substringBefore('?')
    .substringBefore('/')) {
    "chat"                 -> ChatActivity(route.substringAfter('/')
      .substringBefore('?'), route.substringAfter("messageId=", "")
        .substringBefore('&').toLongOrNull() ?: 0,
      threadRoot = route.substringAfter("&threadRoot=", "").toLongOrNull()?.takeIf { it > 0 })
    Routes.AGENT_SEARCH    -> (caller as? HomeActivity)?.agentSearch()
    Routes.CHAT_SEARCH     -> (caller as? ChatActivity)
      ?.takeIf { it.route == Routes.chatRoute(route.substringAfter('/')) }
      ?.searchPage()
    "group_detail"         -> route.substringAfter('/')
      .toIntOrNull()
      ?.let(::GroupDetailActivity)
    "search"               -> SearchActivity(route.endsWith("=users"))
    Routes.FRIEND_REQUESTS -> {
      if (caller is HomeActivity && caller === pages.currentActivity) caller.openRequests()
      null
    }
    Routes.CREATE_GROUP    -> CreateGroupActivity()
    Routes.AGENT_ADMIN     -> route.substringAfter('/')
      .toIntOrNull()
      ?.takeIf { 0 <= it }
      ?.let(::AgentAdminActivity)
    Routes.USER_PROFILE    -> route.substringAfter('/')
      .toIntOrNull()
      ?.takeIf { 0 < it }
      ?.let { UserProfileActivity(it) }
    Routes.EDIT_PROFILE    -> EditProfileActivity()
    Routes.DEVICES         -> DevicesActivity()
    Routes.SETTINGS        -> when (route) {
      Routes.CACHE                 -> CacheActivity()
      Routes.ABOUT                 -> AboutActivity()
      Routes.ACCOUNT_SECURITY      -> AccountSecurityActivity()
      Routes.NOTIFICATION_SETTINGS -> NotificationSettingsActivity()
      Routes.BLOCKED_USERS         -> BlockedUsersActivity()
      Routes.LANGUAGE_SETTINGS     -> LanguageSettingsActivity()
      else                         -> null
    }
    else                   -> null
  }

  internal fun toggleTheme(source: View) {
    if (!started || isFinishing || isDestroyed || reveal.isRunning || !source.isAttachedToWindow ||
      pages.currentActivity !is HomeActivity) {
      return
    }
    val dark = !isNightMode
    reveal.start(source) {
      val write = (application as KerynexApp).changeNightMode(dark)
      refreshNightMode()
      lifecycleScope.launch {
        try {
          write.await()
        } catch (x: Throwable) {
          ensureActive()
          if (x !is java.io.IOException) {
            throw x
          }
          notice(getString(R.string.theme_save_failed))
        }
      }
    }
  }

  override fun dispatchTouchEvent(event: MotionEvent): Boolean {
    if (MotionEvent.ACTION_DOWN == event.actionMasked && ::reveal.isInitialized && reveal.isRunning) {
      // Finish the reveal before forwarding a new gesture to the underlying controls.
      reveal.cancel()
    }
    return super.dispatchTouchEvent(event)
  }

  private fun updateWindowTheme() {
    mountedNight = isNightMode
    enableEdgeToEdge()
    window.setBackgroundDrawable(ColorDrawable(colors.background))
    val stage = pages
    val palette = colors
    stage.background = if (!mountedNight) ColorDrawable(palette.background) else object : ColorDrawable(palette.background) {
      private val bar = android.graphics.Paint().apply { color = palette.elevatedSurface }

      override fun draw(canvas: android.graphics.Canvas) {
        super.draw(canvas)
        // The fullscreen controller removes the top inset for media.
        canvas.drawRect(0f, 0f, bounds.width().toFloat(), stage.paddingTop.toFloat(), bar)
      }
    }
  }

  private fun refreshNightMode() {
    if (mountedNight == isNightMode) {
      return
    }
    updateWindowTheme()
    when (val current = pages.currentActivity) {
      null            -> Unit
      is HomeActivity -> pages.replaceRoot(current.themedCopy(), emptyList(), started)
      // A system change while following the OS can occur on any page, including a camera preview.
      else            -> recreate()
    }
  }

  internal fun previewLanguage(target: android.content.Context, tag: String) {
    (pages.lastMatching { it is HomeActivity } as? HomeActivity)
      ?.prepareLanguage(target, tag)
  }

  internal fun finishLanguageChange() {
    (pages.lastMatching { it is HomeActivity } as? HomeActivity)
      ?.finishLanguage()
  }

  override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
    super.onConfigurationChanged(newConfig)
    if (::pages.isInitialized) {
      if (mountedNight != isNightMode) {
        refreshNightMode()
        return
      }
      if (started) {
        fullscreen.resume()
      }
      pages.afterPageMotion {
        if (!isDestroyed) {
          finishLanguageChange()
          pages.refreshTranslations()
        }
      }
    }
  }

  // An agent search can be covered by a chat and a second, conversation-specific search.
  private fun forEachSearch(action: (SearchActivity) -> Unit) {
    for (route in pages.routes) {
      val page = pages.lastMatching { it is SearchActivity && route == it.route }
      if (page is SearchActivity) {
        action(page)
      }
    }
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    (pages.currentActivity as? IntroActivity)?.let { outState.putInt("intro_page", it.selectedPage) }
    val queries = Bundle()
    forEachSearch { queries.putString(it.route, it.query) }
    outState.putBundle(SEARCH_QUERIES, queries)
    outState.putString("session", session)
    outState.putStringArrayList("stack", ArrayList(pages.routes))
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    pending = NotificationDestination.from(intent)
    if (null != session && null != pending?.routeFor(storage)) {
      authenticate(true)
    } else if (null != session) {
      handleDeepLink(intent)
    }
  }

  private fun handleDeepLink(intent: Intent) {
    val uri = intent.data ?: return
    if ("kerynex" == uri.scheme && "miniapp" == uri.host) {
      intent.data = null
      openMiniAppLink(uri)
    }
  }

  internal fun openMiniAppLink(uri: android.net.Uri) {
    val username = uri.pathSegments.firstOrNull() ?: return
    val owner = session
    lifecycleScope.launch {
      try {
        val agent = withContext(Dispatchers.IO) { users.get()
          .resolveUsername(username) }
        val info = agent?.let { withContext(Dispatchers.IO) { agents.get()
          .getAgentInfo(it.userId) } }
        if (owner == session && started) {
          if (null != agent) {
            miniApp(agent.userId, agent.nickname, info?.miniAppPermissions ?: 0, 0, uri.getQueryParameter("startparam")
              .orEmpty())
          } else {
            notice(getString(R.string.miniapp_agent_not_found))
          }
        }
      } catch (x: Throwable) {
        ensureActive()
        notice(getString(R.string.miniapp_open_failed))
      }
    }
  }

  internal fun miniApp(id: Int, name: String, permissions: Int, conversation: Long, start: String = "") {
    startActivity(Intent(this, MiniAppActivity::class.java)
      .apply {
        this.putExtra(MiniAppActivity.EXTRA_AGENT_USER_ID, id)
        this.putExtra(MiniAppActivity.EXTRA_AGENT_NAME, name)
        this.putExtra(MiniAppActivity.EXTRA_PERMISSIONS, permissions)
        this.putExtra(MiniAppActivity.EXTRA_CONVERSATION_ID, conversation)
        this.putExtra(MiniAppActivity.EXTRA_START_PARAM, start)
      })
  }

  override fun onStart() {
    super.onStart()
    started = true
    if (null != pages.currentActivity) {
      pages.start()
    }
  }

  override fun onResume() {
    super.onResume()
    fullscreen.resume()
    markForeground()
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus && started) {
      fullscreen.resume()
    }
  }

  private fun markForeground() {
    if (null == session) {
      return
    }
    lifecycleScope.launch {
      val helper = withContext(Dispatchers.IO) { notifications.get() }
      if (null != session && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
        foreground = helper
        helper.isForeground = true
      }
    }
  }

  override fun onPause() {
    foreground?.isForeground = false
    foreground = null
    super.onPause()
  }

  override fun onStop() {
    reveal.cancel()
    started = false
    pages.stop()
    fullscreen.restore()
    super.onStop()
  }

  override fun onDestroy() {
    reveal.cancel()
    if (connected?.onForceLogout === logout) {
      connected?.onForceLogout = null
    }
    pages.close()
    if (signOutPresenter.isInitialized()) {
      signOutPresenter.value.close()
    }
    super.onDestroy()
  }
}

// Keep the original account binding until navigation is actually dispatched.
internal class NotificationDestination private constructor(
    private val session: NotificationSession,
    private val route: String,
    val taskId: Long?
) {
    fun routeFor(storage: SecureStorage): String? = route.takeIf { session.matches(storage) }

    companion object {
        fun from(intent: Intent): NotificationDestination? {
            val owner = intent.getStringExtra("recipient_id")
              ?.toIntOrNull() ?: return null
            val session = intent.getStringExtra("session")
              ?.takeIf { it.isNotBlank() } ?: return null
            val conversation = intent.getStringExtra("conversationId")
            val route = when {
                null != conversation -> {
                    val id = conversation.toLongOrNull()
                      ?.takeIf { 0 < it } ?: return null
                    val message = intent.getStringExtra("messageId")
                      ?.toLongOrNull()
                      ?.takeIf { 0 < it } ?: return null
                    val root = intent.getStringExtra("threadRoot")?.toLongOrNull()?.takeIf { it in 1 until message }
                    Routes.chatRoute(id.toString(), message, root)
                }
                intent.getStringExtra("navigateTo") == "friend_requests" -> Routes.FRIEND_REQUESTS
                else -> return null
            }
            intent.removeExtra("conversationId")
            intent.removeExtra("messageId")
            intent.removeExtra("threadRoot")
            intent.removeExtra("navigateTo")
            val task = intent.getStringExtra("taskId")?.toLongOrNull()?.takeIf { it > 0 }
            intent.removeExtra("taskId")
            return NotificationDestination(NotificationSession(owner, session), route, task)
        }
    }
}
