package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.client.Receipt
import io.github.kerynex.android.client.ReceiptBatch
import io.github.kerynex.android.core.CoreCode
import io.github.kerynex.android.core.CoreException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptRefreshTest {
  private val previous = mapOf(1L to Receipt(true, 1), 2L to Receipt(true, 0))
  private val visible = listOf(1L)
  private val offline = Result.failure<ReceiptBatch>(IOException())

  @Test
  fun aNetworkInterruptionRetainsOnlyVisibleReceipts() {
    assertEquals(mapOf(1L to Receipt(true, 1)), refreshReceipts(previous, visible, offline, true))
  }

  @Test
  fun sessionChangesAndPermissionDenialsClearPriorState() {
    val denied = Result.failure<ReceiptBatch>(CoreException(CoreCode.PERMISSION_DENIED, null))
    assertTrue(refreshReceipts(previous, visible, offline, false).isEmpty())
    assertTrue(refreshReceipts(previous, visible, denied, true).isEmpty())
  }

  @Test
  fun successfulPrivacyChangesReplacePriorReadCounts() {
    val response = ReceiptBatch(mapOf(1L to Receipt(true, 0)), emptyList(), 0)
    assertEquals(response.values, refreshReceipts(previous, visible, Result.success(response), true))
  }
}
