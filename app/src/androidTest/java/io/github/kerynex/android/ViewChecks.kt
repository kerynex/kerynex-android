package io.github.kerynex.android

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import io.github.kerynex.android.*
import io.github.kerynex.android.base.Routes
import io.github.kerynex.android.core.*
import io.github.kerynex.android.widgets.*
import org.junit.Assert.*
import org.junit.Test
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kerynex.android.ktv.widget.ActivityLayout

internal fun View.tree(): Sequence<View> = sequence {
  yield(this@tree)
  if (this@tree is ViewGroup) {
    for (index in 0 until childCount) {
      yieldAll(getChildAt(index)
        .tree())
    }
  }
}

internal fun View.text(value: String) = tree()
  .filterIsInstance<TextView>()
  .firstOrNull { value == it.text.toString() }
internal val LauncherActivity.stack get() = window.decorView.tree()
  .filterIsInstance<ActivityLayout>()
  .first()
internal val LauncherActivity.front get() = stack.getChildAt(stack.childCount - 1)
internal fun LauncherActivity.button(description: Int) = front.tree()
  .first { getString(description) == it.contentDescription }
internal fun ActivityScenario<LauncherActivity>.awaitView(description: String, check: LauncherActivity.() -> Boolean) {
  val end = SystemClock.elapsedRealtime() + 14000
  do {
    var ok = false
    onActivity { ok = it.check() }
    if (ok) {
      return
    }
    SystemClock.sleep(60)
  } while (end > SystemClock.elapsedRealtime())
  fail("Timed out waiting for $description")
}

internal fun onHost(block: ActivityScenario<LauncherActivity>.() -> Unit) {
  ActivityScenario.launch(LauncherActivity::class.java)
    .use { scenario ->
      scenario.awaitView("application root") { 0 < stack.childCount && front.isLaidOut }
      scenario.block()
    }
}

internal fun onMain(block: (android.content.Context) -> Unit) {
  val instrumentation = InstrumentationRegistry.getInstrumentation()
  instrumentation.runOnMainSync { block(instrumentation.targetContext) }
}
