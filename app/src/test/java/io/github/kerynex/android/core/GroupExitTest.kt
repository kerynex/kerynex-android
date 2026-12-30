package io.github.kerynex.android.core

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupExitTest {
    @Test
    fun closesOpenScreensForMatchingGroupOnly() = runBlocking {
        val bus = AppEventBus()
        val chat = bus.watchGroupExit(this, 12L)
        val details = bus.watchGroupExit(this, 12L)
        val privateChat = bus.watchGroupExit(this, (3L shl 32) or 12L)
        bus.emitGroupExit(10)
        yield()
        assertFalse(chat.value)
        bus.emitGroupExit(12)
        yield()
        assertTrue(chat.value)
        assertTrue(details.value)
        assertFalse(privateChat.value)
    }

    @Test
    fun rejoiningDoesNotReplayAnOldRemoval() = runBlocking {
        val bus = AppEventBus()
        bus.emitGroupExit(12)
        val reopened = bus.watchGroupExit(this, 12L)
        assertFalse(reopened.value)
        bus.emitGroupExit(12)
        yield()
        assertTrue(reopened.value)
    }
}
