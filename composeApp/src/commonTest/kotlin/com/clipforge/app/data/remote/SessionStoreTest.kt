package com.clipforge.app.data.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Tests the shared part of the platform stores, with a plain string standing in for the encrypted storage. */
class SessionStoreTest {

    private class FakeStringStore(var stored: String? = null) : StringSessionStore() {
        var reads = 0
        override fun readString(): String? = stored.also { reads++ }
        override fun writeString(value: String) {
            stored = value
        }
        override fun deleteString() {
            stored = null
        }
    }

    private val session = StoredSession("token", "usr_1", "Asha Rao", "asha@clipforge.ai")

    @Test
    fun savedSessionCanBeLoadedBack() {
        val store = FakeStringStore()
        store.save(session)

        assertEquals(session, FakeStringStore(store.stored).load())
    }

    @Test
    fun clearForgetsTheSession() {
        val store = FakeStringStore()
        store.save(session)
        store.clear()

        assertNull(store.load())
        assertNull(store.stored)
    }

    @Test
    fun unreadableDataCountsAsLoggedOutAndIsRemoved() {
        val store = FakeStringStore(stored = "not json at all")

        assertNull(store.load())
        assertNull(store.stored)
    }

    @Test
    fun storageIsReadOnlyOnce() {
        val store = FakeStringStore()
        store.save(session)
        val fresh = FakeStringStore(store.stored)

        repeat(5) { fresh.load() }

        assertEquals(1, fresh.reads)
    }

    @Test
    fun refreshTokenIsSavedToo() {
        val store = FakeStringStore()
        store.save(session.copy(refreshToken = "refresh-1"))

        assertEquals("refresh-1", FakeStringStore(store.stored).load()?.refreshToken)
    }

    @Test
    fun loginSavedBeforeRefreshTokensExistedStillLoads() {
        val oldJson = """{"accessToken":"token","userId":"usr_1","name":"Asha Rao","email":"asha@clipforge.ai"}"""

        assertEquals(session, FakeStringStore(oldJson).load())
    }
}
