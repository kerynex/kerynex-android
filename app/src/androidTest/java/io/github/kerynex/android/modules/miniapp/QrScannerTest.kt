package io.github.kerynex.android.modules.miniapp

import io.github.kerynex.android.*
import io.github.kerynex.android.widgets.*
import org.junit.Assert.*
import org.junit.Test

class QrScannerTest {
  @Test
  fun startingAndRetryingRequireExplicitActionAndAllowCancel() = onMain { context ->
    var starts = 0
    var cancels = 0
    val notice = context.scanNotice(false, { ++starts }, { ++cancels })
    notice.text(context.getString(R.string.cancel))!!
      .performClick()
    assertEquals(1, cancels)
    assertEquals(0, starts)
    val failed = context.scanNotice(true, { ++starts }, { ++cancels })
    assertNotNull(failed.text(context.getString(R.string.qr_unavailable)))
    assertEquals(0, starts)
    failed.text(context.getString(R.string.retry))!!
      .performClick()
    assertEquals(1, starts)
  }
}
