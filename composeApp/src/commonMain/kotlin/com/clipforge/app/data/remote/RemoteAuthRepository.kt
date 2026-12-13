package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.AuthProvider
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The real [AuthRepository]: logs in through the Clipforge API.
 *
 * It implements the same interface as the old fake, so the ViewModels and use cases
 * didn't change at all; only [com.clipforge.app.di.AppContainer] picks this class now.
 */
class RemoteAuthRepository(
    private val api: AuthApi,
    private val tokens: TokenStore,
) : AuthRepository {

    private val user = MutableStateFlow<User?>(null)
    override val currentUser: StateFlow<User?> = user.asStateFlow()

    override suspend fun login(email: String, password: String): Result<User> =
        signIn { api.login(email, password) }

    /** Sign-up answers like login (token + user), so the new user is signed in straight away. */
    override suspend fun register(name: String, email: String, password: String): Result<User> =
        signIn { api.register(name, email, password) }

    /** Calls the API, then keeps the token and the user. */
    private suspend fun signIn(call: suspend () -> LoginResponseDto): Result<User> = try {
        val response = call()
        tokens.accessToken = response.accessToken
        val signedIn = response.user.toDomain()
        user.value = signedIn
        Result.success(signedIn)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        Result.failure(e)
    }

    /** The server has no Google/Apple sign-in yet, so say so instead of pretending. */
    override suspend fun loginWith(provider: AuthProvider): Result<User> =
        Result.failure(UnsupportedOperationException(Strings.Errors.providerNotAvailable(provider.label)))

    override suspend fun logout() {
        tokens.accessToken = null
        user.value = null
    }
}
