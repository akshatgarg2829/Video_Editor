package com.clipforge.app.data.push

import com.clipforge.app.domain.model.User
import com.clipforge.app.platform.PushTokenSource
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PushRegistrationTest {
    private class FakeRegistry : DeviceRegistry {
        val calls = mutableListOf<String>()
        var failNext = false
        var hangOnUnregister = false

        override suspend fun register(token: String, platform: String) {
            if (failNext) { failNext = false; error("offline") }
            calls += "register $token $platform"
        }

        override suspend fun unregister(token: String) {
            if (hangOnUnregister) awaitCancellation()
            calls += "unregister $token"
        }
    }

    private class Tokens(var token: String?) : PushTokenSource {
        override val platform = "android"
        override suspend fun token() = token
    }

    private val ana = User("usr_1", "Ana", "ana@test.dev")
    private val ben = User("usr_2", "Ben", "ben@test.dev")

    @Test fun registersOnLoginAndNewTokensOnce() = runTest {
        val registry = FakeRegistry()
        val user = MutableStateFlow<User?>(null)
        val newTokens = MutableSharedFlow<String>(extraBufferCapacity = 4)
        PushRegistration(registry, Tokens("t1"), user, backgroundScope, newTokens).start()
        runCurrent()
        assertTrue(registry.calls.isEmpty(), "nobody logged in")

        user.value = ana
        runCurrent()
        newTokens.emit("t1") // the same token again: nothing to do
        runCurrent()
        newTokens.emit("t2")
        runCurrent()
        assertEquals(listOf("register t1 android", "register t2 android"), registry.calls)
    }

    @Test fun logoutRemovesTheTokenAndTheNextAccountGetsThePhone() = runTest {
        val registry = FakeRegistry()
        val user = MutableStateFlow<User?>(ana)
        val push = PushRegistration(registry, Tokens("t1"), user, backgroundScope, MutableSharedFlow())
        push.start()
        runCurrent()
        push.unregister()
        user.value = null
        runCurrent()
        user.value = ben
        runCurrent()
        assertEquals(listOf("register t1 android", "unregister t1", "register t1 android"), registry.calls)
    }

    @Test fun noFirebaseMeansNothingIsSent() = runTest {
        val registry = FakeRegistry()
        val push = PushRegistration(registry, Tokens(null), MutableStateFlow(ana), backgroundScope, MutableSharedFlow())
        push.start()
        runCurrent()
        push.unregister()
        assertTrue(registry.calls.isEmpty())
    }

    @Test fun offlineRegistrationIsRetriedAndLogoutNeverWaitsLong() = runTest {
        val registry = FakeRegistry().apply { failNext = true }
        val user = MutableStateFlow<User?>(ana)
        val newTokens = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val push = PushRegistration(registry, Tokens("t1"), user, backgroundScope, newTokens)
        push.start()
        runCurrent()
        assertTrue(registry.calls.isEmpty())
        newTokens.emit("t1") // e.g. the next start
        runCurrent()
        assertEquals(listOf("register t1 android"), registry.calls)

        registry.hangOnUnregister = true
        val before = currentTime
        push.unregister()
        assertEquals(PushRegistration.UNREGISTER_TIMEOUT_MS, currentTime - before)
    }
}
