package io.github.kerynex.android.service

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import io.github.kerynex.android.NotificationDestination
import io.github.kerynex.android.client.RpcHeaders
import io.github.kerynex.android.core.AppPreferences
import io.github.kerynex.android.core.NotificationSession
import io.github.kerynex.android.core.SecureStorage
import io.github.kerynex.android.local.LocalDataStore
import io.github.kerynex.android.local.NotificationLedger
import io.github.kerynex.android.ui.navigation.Routes
import io.github.kerynex.android.util.NotificationHelper
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class NotificationSessionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val storage = SecureStorage(object : ContextWrapper(context) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("push_test_$name", mode)
    })
    private val settings = AppPreferences(context)
    private val ledger = NotificationLedger(context)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private lateinit var cache: LocalDataStore
    private lateinit var helper: NotificationHelper
    private val expectDenied = InstrumentationRegistry.getArguments().getString("notificationPermission") == "denied"
    private var alerts = true
    private val owner = 7101
    private val conversation = "7102"
    private val tag = "kerynex_${owner}_$conversation"

    private fun signIn(id: Int = owner) {
        storage.saveTokens(UUID.randomUUID().toString(), UUID.randomUUID().toString(), 3600, id)
    }

    private fun message() = mapOf(
        "recipient_id" to owner.toString(), "session" to storage.notificationSession(),
        "type" to "message", "message_id" to "11", "conversation_id" to conversation,
        "sender_id" to "7103", "sender_name" to "Test", "message" to "Example",
        "message_type" to "1", "created_at" to System.currentTimeMillis().toString()
    )

    @Before
    fun setUp() {
        check(!SecureStorage(context).hasTokens()) { "Use a dedicated logged-out emulator" }
        if (Build.VERSION.SDK_INT >= 33 && !expectDenied) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        cache = LocalDataStore(context)
        helper = NotificationHelper(context, settings, storage, cache, ledger)
        helper.cancelAll()
        storage.clearTokens()
        signIn()
        runBlocking {
            alerts = settings.currentSettings().notificationAlerts
            settings.setNotificationAlerts(true)
        }
    }

    @After
    fun tearDown() {
        if (!::helper.isInitialized) return
        storage.clearTokens()
        helper.cancelAll()
        cache.close()
        runBlocking { settings.setNotificationAlerts(alerts) }
    }

    @Test
    fun sessionSurvivesRefreshButNotLogoutOrAccountSwitch() {
        val bound = requireNotNull(NotificationSession.current(storage))
        val headers = RpcHeaders(storage)
        val first = requireNotNull(headers.forNotification(bound))
        signIn()
        assertTrue(bound.matches(storage))
        assertTrue(first != headers.forNotification(bound))
        signIn(owner + 1)
        assertNull(headers.forNotification(bound))
        helper.withSession(bound) { fail("Old account action ran") }
        signIn()
        assertNull(headers.forNotification(bound))
        val current = requireNotNull(NotificationSession.current(storage))
        storage.clearTokens()
        signIn()
        assertFalse(current.matches(storage))
        assertFalse(helper.matchesSession(owner, ""))
    }

    @Test
    fun notificationDestinationsRequireCurrentSessionAtDispatch() {
        val intent = Intent().putExtra("conversationId", conversation).putExtra("messageId", "12")
        assertNull(NotificationDestination.from(intent))
        intent.putExtra("recipient_id", owner.toString()).putExtra("session", storage.notificationSession())
        val destination = requireNotNull(NotificationDestination.from(intent))
        assertEquals(Routes.chatRoute(conversation, 12), destination.routeFor(storage))
        assertNull(NotificationDestination.from(intent))
        val friends = requireNotNull(NotificationDestination.from(intent.putExtra("navigateTo", "friend_requests")))
        assertEquals(Routes.FRIEND_REQUESTS, friends.routeFor(storage))
        assertNull(NotificationDestination.from(intent.putExtra("conversationId", "invalid").putExtra("messageId", "1")))
        signIn(owner + 1)
        assertNull(destination.routeFor(storage))
        assertNull(friends.routeFor(storage))
        signIn()
        assertNull(destination.routeFor(storage))
    }

    @Test
    fun remoteDataCannotScheduleLocalActions() {
        val data = mapOf("type" to "sync", "recipient_id" to owner.toString(), "device_id" to storage.getDeviceId())
        assertTrue(helper.receivePush(data))
        assertFalse(helper.receivePush(data - "device_id"))
        assertFalse(helper.receivePush(data + ("recipient_id" to "7104")))
        for (kind in listOf("register", "mark_read", "reply", "unknown")) {
            assertFalse(helper.receivePush(data + ("type" to kind)))
        }
        signIn(owner + 1)
        assertFalse(helper.receivePush(data))
        storage.clearTokens()
        assertFalse(helper.receivePush(data))
    }

    @Test
    fun registrationCallbackEnqueuesOnlyWhileSignedIn() {
        val service = KerynexFirebaseService().also { it.notifications = helper }
        val scheduler = WorkManager.getInstance(context)
        fun jobs() = scheduler.getWorkInfosForUniqueWork("kerynex_notifications_${owner}_register")
            .get().map { it.id }.toSet()
        fun register(id: String) {
            service.handleIntent(Intent("com.google.firebase.messaging.FCM_REGISTERED").putExtra("token", id))
        }
        val old = jobs()
        register("")
        assertEquals(old, jobs())
        val fid = UUID.randomUUID().toString()
        register(fid)
        val first = jobs()
        assertTrue((first - old).isNotEmpty())
        register(fid)
        val second = jobs()
        assertTrue((second - first).isNotEmpty())
        storage.clearTokens()
        register(fid)
        assertTrue((jobs() - second).isEmpty())
    }

    @Test
    fun staleWorkCannotRepublishAfterLogout() = runBlocking {
        val data = message()
        fun shortcuts() = ShortcutManagerCompat.getDynamicShortcuts(context).filter { it.id == tag }
        fun visible() = manager.activeNotifications.any { it.tag == tag }
        helper.process(data)
        withTimeout(4000) { while (!visible() || shortcuts().isEmpty()) delay(25) }
        val destination = requireNotNull(NotificationDestination.from(Intent(shortcuts().single().intent)))
        assertEquals(Routes.chatRoute(conversation, 11), destination.routeFor(storage))
        storage.clearTokens()
        helper.cancelAll()
        withTimeout(4000) { while (visible() || shortcuts().isNotEmpty()) delay(25) }
        signIn()
        helper.process(data)
        assertNull(destination.routeFor(storage))
        assertTrue(ledger.messages(owner, conversation).isEmpty())
        assertFalse(visible())
        assertTrue(shortcuts().isEmpty())
    }

    @Test
    fun postingRespectsDevicePermission() = runBlocking {
        assertEquals(!expectDenied, manager.areNotificationsEnabled())
        helper.process(message())
        if (expectDenied) {
            assertTrue(ledger.messages(owner, conversation).isEmpty())
            assertTrue(manager.activeNotifications.none { it.tag == tag })
            assertTrue(ShortcutManagerCompat.getDynamicShortcuts(context).none { it.id == tag })
        } else {
            withTimeout(4000) { while (manager.activeNotifications.none { it.tag == tag }) delay(25) }
        }
    }

    @Test
    fun disabledAlertsAndForegroundConversationDoNotPost() = runBlocking {
        settings.setNotificationAlerts(false)
        helper.process(message())
        assertTrue(ledger.messages(owner, conversation).isEmpty())
        settings.setNotificationAlerts(true)
        helper.isForeground = true
        helper.activeConversationId = conversation
        helper.process(message())
        assertTrue(ledger.messages(owner, conversation).isEmpty())
        assertFalse(manager.activeNotifications.any { it.tag == tag })
    }
}
