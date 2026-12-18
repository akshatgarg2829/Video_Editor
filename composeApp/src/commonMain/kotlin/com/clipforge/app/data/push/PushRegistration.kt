package com.clipforge.app.data.push

import com.clipforge.app.domain.model.User
import com.clipforge.app.platform.PushTokenSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** The server's list of phones to push to (`/api/v1/me/devices`). */
interface DeviceRegistry {
    suspend fun register(token: String, platform: String)
    suspend fun unregister(token: String)
}

/**
 * Keeps the server's list of this user's phones up to date:
 * - someone logs in (or the app opens already logged in): send this phone's token;
 * - Firebase hands out a new token while logged in: send that one;
 * - logging out: take the token off the list first, so the next person on this phone (or nobody)
 *   doesn't get the old account's notifications. That waits at most 2 seconds, so logging out
 *   still feels instant with no connection.
 *
 * A failed registration is simply tried again on the next app start.
 */
class PushRegistration(
    private val registry: DeviceRegistry,
    private val source: PushTokenSource,
    private val currentUser: StateFlow<User?>,
    private val scope: CoroutineScope,
    private val newTokens: Flow<String>,
) {
    private val lock = Mutex()
    private var registeredToken: String? = null
    private var registeredFor: String? = null
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            currentUser.map { it?.id }.distinctUntilChanged().collect { userId ->
                if (userId == null) {
                    lock.withLock { registeredToken = null; registeredFor = null }
                } else {
                    register(source.token(), userId)
                }
            }
        }
        scope.launch {
            newTokens.collect { token -> currentUser.value?.id?.let { register(token, it) } }
        }
    }

    private suspend fun register(token: String?, userId: String) = lock.withLock {
        if (token == null || (token == registeredToken && userId == registeredFor)) return@withLock
        try {
            registry.register(token, source.platform)
            registeredToken = token
            registeredFor = userId
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // No connection or server down: try again next time the app starts.
        }
    }

    /** Called just before the login is forgotten (it still needs the login to reach the server). */
    suspend fun unregister() {
        val token = lock.withLock { registeredToken.also { registeredToken = null; registeredFor = null } } ?: return
        withTimeoutOrNull(UNREGISTER_TIMEOUT_MS) {
            try {
                registry.unregister(token)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Offline: the server forgets the token when Firebase reports it gone, or on the next login here.
            }
        }
    }

    companion object {
        const val UNREGISTER_TIMEOUT_MS = 2_000L
    }
}
