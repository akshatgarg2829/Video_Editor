package com.clipforge.app.data.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the app remembers about a logged-in user between launches: the access token
 * (the "wristband" the server checks, 1 hour), the refresh token (used to get a new
 * wristband, 30 days) and who the user is, so the app can open straight to the Dashboard
 * without waiting for the network.
 */
@Serializable
data class StoredSession(
    val accessToken: String,
    val userId: String,
    val name: String,
    val email: String,
    /** null for logins saved before refresh tokens existed: those end when the access token does. */
    val refreshToken: String? = null,
)

/** Saves the session on the device. Each platform keeps it encrypted (see below). */
interface SessionStore {
    fun load(): StoredSession?
    fun save(session: StoredSession)
    fun clear()
}

/**
 * Base for the platform stores: they only need to keep one string safe. The session is
 * turned into JSON here, and a string that can't be read back (corrupted, or encrypted with
 * a key that no longer exists) is treated as "not logged in".
 *
 * - Android: `AndroidSessionStore` encrypts it with a key from the Android Keystore.
 * - iOS: `KeychainSessionStore` keeps it in the iOS Keychain.
 */
abstract class StringSessionStore : SessionStore {
    protected abstract fun readString(): String?
    protected abstract fun writeString(value: String)
    protected abstract fun deleteString()

    // Decrypting on every API request would be wasteful, so the session is read once and kept in memory.
    private var cached: StoredSession? = null
    private var isLoaded = false

    final override fun load(): StoredSession? {
        if (!isLoaded) {
            cached = readString()?.let { text ->
                runCatching { json.decodeFromString<StoredSession>(text) }.getOrElse {
                    deleteString()
                    null
                }
            }
            isLoaded = true
        }
        return cached
    }

    final override fun save(session: StoredSession) {
        writeString(json.encodeToString(session))
        cached = session
        isLoaded = true
    }

    final override fun clear() {
        deleteString()
        cached = null
        isLoaded = true
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** Forgets everything when the app closes. Used in tests. */
class InMemorySessionStore(private var session: StoredSession? = null) : SessionStore {
    override fun load(): StoredSession? = session
    override fun save(session: StoredSession) {
        this.session = session
    }
    override fun clear() {
        session = null
    }
}
