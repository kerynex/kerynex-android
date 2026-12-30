package io.github.kerynex.android.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kerynex.android.core.AppPreferences
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.local.LocalDataStore
import io.github.kerynex.android.local.NotificationLedger
import io.github.kerynex.android.util.NotificationHelper
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class NotificationRenderingTest {
    @Test
    fun aggregatesDeduplicatesAndClearsOnlyReadMessages() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        check(!SecureStorage(context).hasTokens()) { "Notification tests require a dedicated logged-out emulator" }
        // Keep the test session out of the application's background session restore.
        val isolatedContext = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                super.getSharedPreferences("notification_test_$name", mode)
        }
        val secure = SecureStorage(isolatedContext)
        secure.saveTokens("instrumentation-access", "instrumentation-refresh", 3600, 7001)
        val ledger = NotificationLedger(context)
        val cache = LocalDataStore(context)
        val helper = NotificationHelper(context, AppPreferences(context), secure, cache, ledger)
        val manager = context.getSystemService(NotificationManager::class.java)
        try {
            helper.cancelAll()
            val data = mapOf("type" to "message", "recipient_id" to "7001", "session" to secure.notificationSession(), "conversation_id" to "7002", "sender_id" to "7003", "sender_name" to "Test sender", "group_name" to "Notification test", "message_type" to "1", "message" to "hello", "created_at" to "${System.currentTimeMillis()}")
            helper.process(data + ("message_id" to "1"))
            helper.process(data + ("message_id" to "2"))
            helper.process(data + ("message_id" to "2"))
            assertEquals(2, ledger.messages(7001, "7002").size)
            // NotificationManager publishes and cancels notifications asynchronously.
            fun current() = manager.activeNotifications.singleOrNull { it.tag == "kerynex_7001_7002" }?.notification
            withTimeout(3000) {
                while (current()?.extras?.getParcelableArray(Notification.EXTRA_MESSAGES)?.size != 2) delay(25)
            }
            val notification = requireNotNull(current())
            assertEquals(2, notification.actions.size)
            assertEquals(2, notification.extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.size)
            helper.process(data + mapOf("type" to "read", "message_id" to "1"))
            assertEquals(listOf("2"), ledger.messages(7001, "7002").map { it["message_id"] })
            helper.process(data + mapOf("type" to "read", "message_id" to "2"))
            helper.process(data + ("message_id" to "1"))
            assertTrue(ledger.messages(7001, "7002").isEmpty())
            withTimeout(3000) {
                while (current() != null) delay(25)
            }
            assertNull(current())
            assertFalse(helper.matchesSession(7002, secure.notificationSession()))
            assertFalse(helper.matchesSession(7001, "old-session"))
        } finally {
            helper.cancelAll()
            secure.clearTokens()
            cache.close()
        }
    }
}
