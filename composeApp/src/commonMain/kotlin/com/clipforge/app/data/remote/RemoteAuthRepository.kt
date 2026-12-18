package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.AuthProvider
import com.clipforge.app.domain.model.SessionCheck
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The real [AuthRepository]: logs in through the Clipforge API and remembers the login
 * on the device, so the user stays logged in after closing the app.
 */
class RemoteAuthRepository(
    private val api: AuthApi,
    private val sessions: SessionStore,
    /** Runs work that must not hold up the screen, like telling the server about a logout. */
    private val backgroundScope: CoroutineScope,
    /** Runs while still logged in, just before logging out (stop push notifications to this phone). */
    private val beforeLogout: suspend () -> Unit = {},
) : AuthRepository {

    // Starts with the saved user, if any: the app can open straight to the Dashboard.
    private val user = MutableStateFlow(sessions.load()?.toUser())
    override val currentUser: StateFlow<User?> = user.asStateFlow()

    override suspend fun login(email: String, password: String): Result<User> =
        signIn { api.login(email, password) }

    /** Sign-up answers like login (token + user), so the new user is signed in straight away. */
    override suspend fun register(name: String, email: String, password: String): Result<User> =
        signIn { api.register(name, email, password) }

    /** Calls the API, then saves both tokens and the user on the device. */
    private suspend fun signIn(call: suspend () -> LoginResponseDto): Result<User> = try {
        val response = call()
        val signedIn = response.user.toDomain()
        sessions.save(response.toStoredSession())
        user.value = signedIn
        Result.success(signedIn)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        Result.failure(e)
    }

    /** The server has no Google/Apple sign-in yet, so say so instead of pretending. */
    override suspend fun loginWithGoogle(idToken: String): Result<User> = signIn { api.google(idToken) }

    override suspend fun loginWith(provider: AuthProvider): Result<User> =
        Result.failure(UnsupportedOperationException(Strings.Errors.providerNotAvailable(provider.label)))

    /**
     * Forgets the login on this device straight away, then tells the server in the background
     * so the refresh token can't be used any more. If the server can't be reached, logout still
     * works on the phone; the refresh token then simply expires on its own.
     */
    override suspend fun logout() {
        val refreshToken = sessions.load()?.refreshToken
        if (refreshToken != null) beforeLogout()
        forget()
        if (refreshToken != null) {
            backgroundScope.launch { runCatching { api.logout(refreshToken) } }
        }
    }

    private fun forget() {
        sessions.clear()
        user.value = null
    }

    /**
     * Asks `GET /auth/me` whether the saved login still works:
     * - 200: still valid. Also refreshes the name and email in case they changed.
     *   An expired access token is renewed on the way with the refresh token (see [authorizedCall]).
     * - 401: the refresh token is expired too, or the account is gone. Forget the login.
     * - No connection: keep the login and try again next time (the app works offline-first).
     */
    override suspend fun checkSession(): SessionCheck {
        val saved = sessions.load() ?: return SessionCheck.SignedOut
        return try {
            val fresh = api.me().toDomain()
            // Load again: a refresh during me() may have saved new tokens.
            val latest = sessions.load() ?: saved
            sessions.save(latest.copy(userId = fresh.id, name = fresh.name, email = fresh.email))
            user.value = fresh
            SessionCheck.Active
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException.Http) {
            if (e.status == 401) {
                forget()
                SessionCheck.Expired
            } else {
                SessionCheck.Offline // server trouble (e.g. 500): don't log the user out for that
            }
        } catch (e: ApiException) {
            SessionCheck.Offline
        }
    }

    /** The name or email changed on the server (Account screen): keep the saved login in step. */
    fun userChanged(fresh: User) {
        sessions.load()?.let { sessions.save(it.copy(userId = fresh.id, name = fresh.name, email = fresh.email)) }
        user.value = fresh
    }

    /** The account was deleted: forget the login on this phone. */
    fun accountDeleted() = forget()

    private fun StoredSession.toUser() = User(id = userId, name = name, email = email)
}
