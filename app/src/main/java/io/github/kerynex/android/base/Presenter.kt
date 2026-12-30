package io.github.kerynex.android.base

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

open class Presenter {
  protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  open fun close() {
    scope.cancel()
  }
}
