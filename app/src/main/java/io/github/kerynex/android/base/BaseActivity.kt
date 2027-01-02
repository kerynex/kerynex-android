package io.github.kerynex.android.base

import android.app.AlertDialog
import android.view.View
import android.view.WindowManager
import androidx.core.view.WindowInsetsCompat
import io.github.kerynex.android.LauncherActivity
import io.github.kerynex.android.R
import io.github.kerynex.android.ktv.base.VirtualActivity
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow

internal abstract class BaseActivity(final override val route: String) : VirtualActivity() {
  protected val host get() = context as LauncherActivity
  protected val providers get() = host.providers
  protected val safety by lazy { SafetyDialogs(host, own(providers.safety.get()), ::show, ::showPicker) { visible != null } }
  protected val lifetime = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val presentations = mutableListOf<Presenter>()
  private val bindings = mutableListOf<CoroutineScope.() -> Unit>()
  private var visible: CoroutineScope? = null
  private var dialog: AlertDialog? = null

  private var review: Long? = null

  internal fun requestReview(id: Long) {
    review = id
    if (visible != null) showReview()
  }

  private fun showReview() {
    val id = review ?: return
    review = null
    safety.review(id)
  }

  protected fun <P : Presenter> own(presenter: P): P {
    presentations.add(presenter)
    return presenter
  }

  protected fun <T> watch(flow: Flow<T>, render: (T) -> Unit) {
    if (!lifetime.isActive) {
      return
    }
    val subscribe: CoroutineScope.() -> Unit = {
      launch {
        flow.collect { value ->
          ensureActive()
          render(value)
        }
      }
    }
    bindings.add(subscribe)
    visible?.subscribe()
  }

  protected fun contact(peer: Int): String? {
    val self = host.storage.getUserId()
    if (0 < self && 0 < peer) {
      val id = (maxOf(self, peer)
        .toLong() shl 32) or minOf(self, peer)
          .toLong()
      open(Routes.chatRoute(id.toString()))
      return id.toString()
    }
    return null
  }

  protected fun open(route: String, origin: (() -> View?)? = null) {
    host.page(route)
      ?.let {
        it.origin = origin
        presentActivity(it)
      }
  }

  internal fun navigateTo(route: String) {
    open(route)
  }

  protected fun back() {
    host.currentFocus?.hideIme()
    finish()
  }

  private fun showPicker(picker: AlertDialog) {
    dialog?.dismiss()
    dialog = picker
    picker.show()
  }

  protected fun show(builder: AlertDialog.Builder): AlertDialog {
    dialog?.dismiss()
    return builder.create()
      .also {
        dialog = it
        if (!resizeForKeyboard) {
          it.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        }
        it.show()
      }
  }

  protected fun confirm(title: Int, message: String, yes: () -> Unit) {
    show(
      AlertDialog.Builder(host)
        .setTitle(title)
        .setMessage(message)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.confirm) { _, _ -> yes() }
    )
  }

  protected fun logoutButton(allDevices: Boolean): ProgressButton = with(host) {
    val title = if (allDevices) R.string.account_logout_all else R.string.settings_logout
    val message = if (allDevices) R.string.account_logout_all_message else R.string.settings_logout_message
    val button = ProgressButton(host)
      .apply {
        this.setText(title)
        this.destructive()
        this.press(colors.surface, 20) {
          confirm(title, getString(message)) { signOut(allDevices) }
        }
      }
    watch(signOutState) { button.loading = it.isSaving }
    button
  }

  protected fun choose(title: Int, choices: List<Pair<String, () -> Unit>>, renderEmoji: Boolean = false) {
    val menu = host.items()
    menu.showRows(choices.mapIndexed { index, (title, action) ->
      ListRow(index.toString(), title) {
        host.entry(title, renderEmoji = renderEmoji) {
          dialog?.dismiss()
          action()
        }
      }
    })
    show(
      AlertDialog.Builder(host)
        .setTitle(title)
        .setView(menu)
    )
  }

  open fun interceptBack() = false
  open val resizeForKeyboard: Boolean get() = false
  open val fullscreen: Boolean get() = false

  open fun insets(value: WindowInsetsCompat, bars: Int, keyboard: Int): Int =
    if (resizeForKeyboard) maxOf(bars, keyboard) else bars

  final override fun onCreate(): View = onCreateView()
    .also { view ->
      if (null == view.background) {
        view.setBackgroundColor(host.colors.background)
      }
    }

  protected abstract fun onCreateView(): View

  override fun onStart() {
    if (null != visible || !lifetime.isActive) {
      return
    }
    // Each virtual page can be covered while its host and its business jobs remain active.
    val active = CoroutineScope(lifetime.coroutineContext + SupervisorJob(lifetime.coroutineContext.job))
    visible = active
    showReview()
    bindings.toList()
      .forEach { it(active) }
  }

  override fun onStop() {
    val previous = visible
    visible = null
    previous?.cancel()
  }

  override fun onDestroy() {
    visible?.cancel()
    visible = null
    dialog?.dismiss()
    dialog = null
    host.release(this)
    lifetime.cancel()
    presentations.forEach { it.close() }
    presentations.clear()
    bindings.clear()
  }
}
