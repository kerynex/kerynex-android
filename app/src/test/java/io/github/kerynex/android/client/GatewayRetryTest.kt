package io.github.kerynex.android.client

import org.junit.Assert.assertEquals
import org.junit.Test

class GatewayRetryTest {
    @Test
    fun defaultRouteCallbacksIgnoreDuplicatesAndLateLoss() {
        val route = GatewayRoute("wifi")
        assertEquals(false, route.available("wifi"))
        assertEquals(true, route.available("cellular"))
        route.lost("wifi")
        assertEquals(false, route.available("cellular"))
        assertEquals(true, route.available("wifi"))
    }

    @Test
    fun reconnectsAfterOfflineLaunchAndRestoredRoute() {
        val route = GatewayRoute<String>(null)
        assertEquals(true, route.available("wifi"))
        route.lost("wifi")
        assertEquals(true, route.available("wifi"))
        assertEquals(false, route.available("wifi"))
    }

    @Test
    fun longOutagesNeverOverflowIntoImmediateRetries() {
        val expected = listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L)
        assertEquals(expected, (0..5).map(::gatewayRetryDelayMillis))
        for (attempt in listOf(6, 61, 62, 63, 64, 100, Int.MAX_VALUE)) {
            assertEquals(30_000L, gatewayRetryDelayMillis(attempt))
        }
    }
}
