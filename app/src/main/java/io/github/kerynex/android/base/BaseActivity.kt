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
  protected val lifetime = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val presentations = mutableListOf<Presenter>()
  private val bindings = mutableListOf<CoroutineScope.() -> Unit>()
  private var visible: CoroutineScope? = null
  private var dialog: AlertDialog? = null

  protected fun <P : Presenter> own(presenter: P): P {
    presentations.add(presenter)
    return presenter
  }

  protected fun <T> watch(flow: Flow<T>, render: (T) -> Unit) {
    val subscribe: CoroutineScope.() -> Unit = { launch { flow.collect { render(it) } } }
    bindings.add(subscribe)
    visible?.subscribe()
  }

  protected fun contact(peer: Int) {
    val self = host.storage.getUserId()
    if (0 < self && 0 < peer) {
      val id = (maxOf(self, peer)
        .toLong() shl 32) or minOf(self, peer)
          .toLong()
      open(Routes.chatRoute(id.toString()))
    }
  }

  protected fun open(
    route: String,
    clicked: View? = null,
    originReady: (() -> Boolean)? = null,
    origin: (() -> View?)? = null
  ) {
    host.page(route)
      ?.let {
        it.origin = origin
        it.originReady = originReady
        presentActivity(it, clicked)
      }
  }

  internal fun navigateTo(route: String) {
    open(route)
  }

  protected fun back() {
    host.currentFocus?.hideIme()
    finish()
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

  protected fun choose(title: Int, choices: List<Pair<String, () -> Unit>>) {
    val menu = host.items()
    menu.showRows(choices.mapIndexed { index, (title, action) ->
      ListRow(index.toString(), title) {
        host.entry(title) {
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
    val active = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    visible = active
    bindings.toList()
      .forEach { it(active) }
  }

  override fun onStop() {
    visible?.cancel()
    visible = null
  }

  override fun onDestroy() {
    dialog?.dismiss()
    dialog = null
    host.release(this)
    lifetime.cancel()
    presentations.forEach { it.close() }
    bindings.clear()
  }
}
